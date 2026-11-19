# Phase 12 repair-01 re-review: code-reviewer report (verbatim)

Scope: repair-01 (I-8 items 1–11, 13, 15) against `review-report.md`, on `infra/**` and
`scripts/**`, plus the human's re-run plans: toggles off 160/0/0, sha256 `da17557b…`; both on
193/0/0, sha256 `b2ad5cbd…`.

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: ScholarChain Phase 12, re-review of repair-01 (I-8 items 1-11, 13 and 15) against review-report.md. Scope: infra/** and scripts/** (untracked; .terraform/ skipped), plus the re-run plans in /tmp/claude-1001/phase-12-plans/.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob. I did not open the binary .tfplan files.
TEST RESULTS: Reported, not observed. From the validation log (docs/agent-runs/phase-12/logs/phase-12-validation.log:120-181):
- fmt -check rc=0; validate succeeds in bootstrap, envs/course and envs/emulator; bash -n and shellcheck are clean on all 3 scripts.
- The human re-ran both plans with scholarchain-ro:
  - toggles off: 160/0/0, sha256 da17557b…
  - both on: 193/0/0, sha256 b2ad5cbd…
  - The orchestrator recomputed both checksums (MATCH). I did not.
VALIDATION RESULTS:
- I read every changed .tf file in both data_lake instances, iam, network, runtime_compute, observability and messaging, plus envs/course, envs/emulator, the bootstrap lock file and versions.tf, the README and all 3 scripts.
- I grepped and partially read both plan texts:
  - Counted 160 "will be created" headers in toggles-off and tallied them by module.
  - Listed every toggled resource in both-on.
- In both plan files the record files read 0 to change and 0 to destroy, and there is no "destroyed" or "replaced" line.
ASSUMPTIONS:
- Terraform semantics: a targeted non-destroy plan pulls in the target's dependencies; a targeted destroy pulls in its dependents.
- Saved-plan apply and tee/redirect/os.Create keep the mode of an existing file.
- EMR managed-scaling limits exclude the primary node.
- None of this was observed here.
RISKS:
- cleanup.sh has never been run, and no course state exists yet. The targeted-destroy design is verified by reading the code only.
- Both plans are on a dirty, untracked tree at 1ddef6b. Any further edit voids da17557b… and b2ad5cbd….
MANUAL ACTION REQUIRED:
- The human signs the two checksums (da17557b…, b2ad5cbd…).
- Optional: chmod 600 the existing files in /tmp/claude-1001/phase-12-plans/ (or delete the .tfplan files after signing). They are mode 644 and hold the <budget-email> and <account-id> in clear.
- The human runs `aws cloudtrail describe-trails` for I-9 item 16.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human signs both plan checksums (I-12). The minor and note findings below are at the human's discretion and do not block.

VERDICT: APPROVE
```

## I-8 items

| Item | Result | Evidence (file:line) |
|---|---|---|
| 1. Cleanup keeps the evidence | PASS | **Default run keeps logs, reports and state bucket:**<br>- `envs/course/main.tf:68-93`: logs and reports live in a separate `module.data_lake_evidence`, with `cleanup_mode = var.cleanup_mode && var.cleanup_delete_evidence_buckets`.<br>- Plan lines 1104 and 1155: `force_destroy = false`.<br>- `cleanup.sh:228-229`: the delete list is `state list` minus `module.data_lake_evidence.`.<br>- `cleanup.sh:261-264`: every `-target` comes from that delete list.<br>- `cleanup.sh:324-326`: refuses if the destroy plan destroys or replaces anything in the evidence module.<br>- `cleanup.sh:241`: the state bucket is not in this state.<br>**Dependents cannot pull evidence into the destroy:**<br>- The evidence module's resources reference only themselves, `var.*`, the foundation module's local `name_prefix` (foundation has no resources: `modules/foundation/main.tf:1-19`), and `data.aws_caller_identity`.<br>- The CloudTrail trail (`budget_audit`, with `depends_on = [module.data_lake_evidence]`, `main.tf:178`), the EMR log URI (`main.tf:194`) and the IAM policies (`main.tf:130`) all depend on the evidence module, not the reverse.<br>- So a targeted destroy of them never reaches the evidence module, and line 324 is the backstop.<br>**Evidence-deletion flag:**<br>- Refuses unless the location is non-blank (`cleanup.sh:141`).<br>- The manifest must be a non-empty regular file (142-144), every line must be in sha256sum format (148-152), and no path may be absolute or contain `..` (154).<br>- It needs at least one `reports/` and one `logs/` entry (163-165), and `sha256sum --check --quiet --` must pass from the manifest's own directory (167-170).<br>- The check runs at preflight, before init (185-187).<br>**Ordering, safety and side effects:**<br>- The DELETE and KEEP lists print at step 4 (233-246), before the first change at step 6.<br>- Destroy mode refuses inside an agent session (183) and refuses any profile other than the admin one (184).<br>- Strict mode is on (61). Every expansion is quoted and targets are array elements. The location is printed only with `%s`. A manifest name starting with `-` fails closed.<br>- No other side effects: bucket names (formula at `data_lake/main.tf:22`), lifecycle, versioning (`setintersection`) and the CloudTrail statements (logs only, trail name passed to the evidence instance) are unchanged. The plan shows the same 46 bucket-family resources (33 + 13).<br>- The emulator root still uses the default 7 purposes with a null trail name (`envs/emulator/main.tf:80-88`), so it is unchanged. |
| 2. EMR DeleteObject | PASS | `iam/main.tf:438-446`: only `s3:DeleteObject`, only on `curated/*`, `graph/*` and `reports/*`. No DeleteObjectVersion. raw, artifacts and logs get no delete. |
| 3. No unlisted apply | PASS | - `cleanup.sh:288-290`: the change plan is saved with `-out` and teed in full.<br>- 291-298 and 312: refuses on any add or destroy, or on a "must be replaced" / "will be replaced" line.<br>- 316: applies exactly the saved file.<br>- 321-332: the destroy is a saved plan, printed and applied as that file.<br>- There is no `-auto-approve` anywhere. Toggles are taken from state (253-254), so the change plan cannot remove toggled resources. |
| 4. api SG tag | PASS | - `network/main.tf:235-241`: no `emr_tag`.<br>- Toggles-off plan lines 3451-3475: tags are Name only.<br>- Both-on plan: the api SG block is 3920-3945, and the first EMR tag is at 3960, inside emr_core.<br>- Twelve tag lines in total = VPC, 2 app subnets and 3 EMR SGs, each counted in tags and tags_all. |
| 5. Loader table scope | PASS | - `iam/main.tf:36-40` and `:303-317` limit writes to `loader_writable_tables` and their `/index/*`.<br>- `iam/variables.tf:100-104` defaults to RunLedger, EntityLinkCache and ArtifactRegistry, so the loader cannot write EvidenceBundle or QuerySession or their indexes.<br>- No other loader DynamoDB grant exists: grep of all `.tf`; the neptune module grants only neptune-db.<br>- The table list is infra-engineer's assumption, as the README says (230-233). Phase 7 confirms it. |
| 6. One port value | PASS | **One value per port:**<br>- `envs/course/main.tf:64-65` passes `api_port` and `neptune_port` to the network module; `:214` passes the Neptune port; `:256` passes `api_port` to runtime_compute.<br>- `runtime_compute/main.tf:21-25`: an api service with no port inherits `api_port`.<br>**Mismatch fails at plan time:**<br>- `runtime_compute/main.tf:248-251`: a precondition requires the ingress port to equal `api_port`.<br>**Plan:**<br>- Both-on: 8080 in the SG rules (4723-4779) and the service registry (5645); 8182 in Neptune (3550, 3587) and its rules. |
| 7. Thresholds as variables | PASS | - `runtime_compute/main.tf:177-179, 201-203`; `observability/main.tf:39-41, 53-55, 67-69`; root variables at `envs/course/variables.tf:116-188`, wired at `main.tf:152-157, 258-263`.<br>- Plan values match the old literals: CPU 60/120/60 and queue 10/300/60 (both-on 5475-5503); alarm 85/300/3 (off 4773-4796); DLQ 0/300/1 (4811-4825). |
| 8. README counts and cost | PASS (see note 6) | - README:111 says 4 alarms, matching the plan (api_cpu, neptune_cpu and 2 DLQ alarms).<br>- README:86 and :116 give the cap as 1 primary plus 4 nodes, $0.60/h plus EBS. |
| 9. Bootstrap lock file | PASS | `bootstrap/.terraform.lock.hcl:5-6` reads `6.73.0` / `~> 6.73`, matching `bootstrap/versions.tf:7`. All 3 lock files agree. |
| 10. emulator `--apply` refusal | PASS | `emulator-check.sh:69-72`: a `CLAUDECODE` refusal before any AWS or terraform call, only when `--apply` is given. |
| 11. umask in plan.sh | PASS as worded; only partly effective (finding 2) | `plan.sh:114-116`: `umask 077` before `mkdir -p`. It covers only a new directory and new files. The modes the orchestrator observed (`-rw-r--r--`) are explained by the directory and files existing before the run. |
| 13. Worker-scaling comment | PASS | `runtime_compute/main.tf:187-190` matches the behaviour, and so does README:199-201. |
| 15. DLQ TLS deny | PASS | - `messaging/main.tf:73-100`: Deny `sqs:*` when `aws:SecureTransport` is false, on each DLQ ARN.<br>- Plan lines 3229 and 3237 create `aws_sqs_queue_policy.dlq` for embedding-work and graph-load. |

## New findings, ranked

None are blocker or major.

| # | Severity | File:line | Failing scenario | Impact | Owner |
|---|---|---|---|---|---|
| 1 | MINOR | `scripts/cleanup.sh:20, 245, 340`; README:247; `modules/data_lake/main.tf:123-136` and `:97-103`; toggles-off plan 1216-1229 and 1253-1255 | A default cleanup runs at course end, and instructor approval of the archive location takes longer than 30 days after the last run. | The script prints "KEEP … every object" and "RETAINED … with all their objects", but the evidence instance keeps its lifecycle rules:<br>- The logs bucket expires every object after 30 days.<br>- The reports bucket expires noncurrent versions after 30 days. That includes objects that EMR DeleteObject (item 2) turned into delete markers.<br>The "kept" logs therefore disappear silently. Once the logs bucket is empty, the archive gate (165) can never pass.<br>The 30-day expiry was accepted for runs (I-9 item 16). The claim that the objects are kept after cleanup is not true.<br>Fix: either state the 30-day decay in the KEEP output and the README, or expose `log_retention_days` and `noncurrent_version_days` for the evidence instance as root variables so the human can extend them before cleanup. | infra-engineer |
| 2 | MINOR | `scripts/plan.sh:114-116`; `scripts/cleanup.sh:200-201`; README:361 | The out-dir already exists. Observed: the files in `/tmp/claude-1001/phase-12-plans/` are 644. | `umask` does not change an existing directory, and tee, `>` and terraform `-out` keep an existing file's mode. So the README:361 claim "the plan files in its out-dir are owner-only" is refuted by the observed modes.<br>The `.tfplan` files hold the <budget-email> and <account-id>. For cleanup.sh, a pre-existing default `/tmp/scholarchain-cleanup` also holds the saved plans that the script later applies.<br>Practical exposure is low on a single-user WSL host, and lower if `/tmp/claude-1001` is 0700 (I did not verify that).<br>Fix: `chmod 700` the out-dir and refuse it if another user owns it, and remove or `chmod 600` existing outputs before writing, or use `mktemp -d`. | infra-engineer |
| 3 | NOTE | `scripts/cleanup.sh:242-243` with `:190` | `--list-only --delete-evidence-buckets` with no manifest. | It prints "archive checked above" when no check ran. Cosmetic: list mode changes nothing. | infra-engineer |
| 4 | NOTE | `modules/iam/variables.tf:100-104` | Phase 7 adds EvidenceBundle to `loader_writable_tables`. | Item 5 holds only by the default value. A `validation` block that rejects EvidenceBundle and QuerySession would make it structural. | infra-engineer |
| 5 | NOTE | `scripts/cleanup.sh:228`; I-8 item 1 | A default cleanup at course end. | The DynamoDB tables RunLedger and EvidenceBundle (PITR on) are destroyed without an archive gate. This matches I-8, which scopes "evidence" to the reports and logs buckets. The human should confirm that no grading evidence lives only in those tables. | human decision (infra-engineer if changed) |
| 6 | NOTE | `infra/terraform/README.md:127` (also 86, 116) | Reading the 5-node-cap cost. | **Line 127:** "about $16 with the NAT and EBS" is wrong. The README's own unit prices give $14.40 + $1.20 + 5 × $0.02 × 24 = $18.00.<br>**Line 116:** "$0.42 per hour all-in" leaves out EBS.<br>**Line 86:** "may add up to 4 core and task nodes" is wrong. `maximum_capacity_units` = 4 is the total for core and task nodes, so EMR can add only 2 beyond the base 2 core nodes. The stated cap of "1 primary plus 4" is correct.<br>This is estimate arithmetic (I-6) and does not block. | infra-engineer |
| 7 | NOTE | `scripts/cleanup.sh:248`; both plan texts | Archiving cleanup or plan output as evidence. | The `bucket_names` output and the plan texts contain the <account-id> in bucket names and the CloudTrail ARN. Redact before anything goes under `docs/agent-runs/**`. No versioned file under infra/, scripts/ or docs/agent-runs/phase-12/ contains it (grepped). | human (evidence handling) |

No regressions found:
- **IAM:** no new wildcard. The DLQ policies use `Principal *` only in a Deny, as the main queues do.
- **Exposure and hardcoding:** no new public exposure, and no new hardcoded ID or threshold.
- **Emulator root:** functionally unchanged.
- **Infra-engineer's `terraform fmt` shell write:** it falls under I-13 and is not a finding.

## The re-run plans

All PASS:
- **No destroy or replace in either plan.** Both have only `Plan:` lines with 0 to change and 0 to destroy (off:5195, on:6150).
- **Toggles-off has no hourly resource.** It has no NAT, EIP, `app_egress` route, EMR, Neptune, ECS, VPC link, Cloud Map or interface endpoint.
- **The +2 is exactly the two DLQ policies.** My tally of toggles-off by module is 160: budget 2, data_lake 33, data_lake_evidence 13, dynamodb 5, ecr 6, iam 20, messaging 10, network 55, observability 9, s3_vectors 6, workflow 1. Messaging is the only module whose count changed (+2, lines 3229 and 3237). That gives 158 + 2.
- **Both-on adds exactly 33:**
  - EMR: 3
  - Neptune: 9 managed resources
  - NAT, EIP and route: 3
  - runtime_compute: 18
  - 160 + 33 = 193.
- **Logs and reports are under `module.data_lake_evidence`** (off:1093-1363), with all 4 public-access flags set, SSE-S3, and the CloudTrail statements on logs only.
- **No email or secret value.**
  - No `@` appears in either plan text.
  - There is no `secret_string` and no `aws_secretsmanager_secret_version`.
  - The budget notification blocks are masked as sensitive.
- **Checksums:** not recomputed by me (reported MATCH by the orchestrator).

## Deferred items (I-9)

- **12:** still deferred. `GetSecretValue` remains on the api role (`iam/main.tf:176-184`). README:359-360 states it.
- **16:** still deferred and stated at README:356-358.
- **14:** a report-content item, corrected in the validation log. It needs no README entry.

## Spec-gate checklist

- **No unexplained destroy or replacement of stateful resources:** PASS (0/0 in both plans).
- **IAM scoped to actual resources and actions:** PASS.
  - Items 2, 4 and 5 are fixed.
  - The remaining wildcards are unchanged and justified, as in review-report.md.
  - Item 12 is deferred.
- **Buckets and databases not public:** PASS.
  - The evidence instance has the 4 public-access flags and a TLS deny.
  - Neptune and the security groups are unchanged, and no ingress rule uses a CIDR.
- **Default capacity bounded:** PASS. The validation guards are unchanged: EMR max 4, ECS max_count ≤ 4 with defaults of 2, desired 0.
- **Secrets not in source or plan output:** PASS.
- **Human reviews and signs the plan:** n/a. Pending (da17557b…, b2ad5cbd…).
- **Code reviewer approves:** PASS (this verdict).
- **T3 toggles remove every hourly resource:** PASS.
- **T13 scripts:** PASS.
  - Strict mode is on, there are no prompts, and the markers are greppable.
  - cleanup lists before any change, needs a flag, and refuses inside an agent session.
  - plan output is never hidden.
- **T14:** PASS. The emulator `--apply` refusal is added.
- **T6, T7, T8, T9, T10, T11, T12, T15:** unchanged from review-report.md (PASS). I did not re-verify the parts the repair did not touch.

FINDINGS BY OWNER
- infra-engineer: 1, 2, 3, 4, 6 (and 5 if the human changes the scope)
- human: 5 (scope decision), 7 (evidence redaction)

(File paths in the tables are relative to the repository root, or to `infra/terraform/` for
`envs/**`, `modules/**` and `README`.)

## Orchestrator verification (read-only, 2026-11-19)

- `stat` shows `/tmp/claude-1001` is mode `drwx------`, owned by the human's user. So finding 2's
  practical exposure is limited to that user. `/tmp/claude-1001/phase-12-plans` itself is
  `drwxr-xr-x`.
- The I-13 cited by the reviewer is in `decisions.md:47`.
