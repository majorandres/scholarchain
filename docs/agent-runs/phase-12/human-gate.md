# Phase 12 — Human gate

- Phase: 12, AWS infrastructure in Terraform (run early, in parallel with Phase 6, by T1)
- Reviewer: Andres Popoca
- Date: 2026-11-19
- Claude Code: 2.1.316 (native Linux install in WSL2 Ubuntu 22.04; auto-update disabled)
- Agents: infra-engineer (Sonnet 5.5); code-reviewer (Opus 5.5); orchestrator (Opus 5.5).
- Work order: prompt.md (spec Phase 12 text verbatim plus T1 to T15). The human decisions are decisions.md, I-1 to I-15.
- Terraform 1.17.1, AWS provider 6.73.0 (pinned `~> 6.73`, locked in all three roots).

## What was reviewed
- agent-report-infra-w1.md, -w2a.md, -w2b.md and -r1.md; logs/phase-12-validation.log; diff-infra.patch and diff-scripts.patch.
- review-report.md: REQUEST_CHANGES, with 2 MAJOR, 8 MINOR and 6 NOTE findings.
- review-report-r1.md: APPROVE, with 2 MINOR and 5 NOTE findings, none blocking.
- The bootstrap stack was read by the planning session before the human applied it (I-1).
- No constitutional file and no application source is in the change set. Only `infra/terraform/**`, `scripts/**` and this folder.

## Spec gate
| Gate item | Result | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | PASS | Toggles off: 160 to add, 0 to change, 0 to destroy. Both on: 193 to add, 0 to change, 0 to destroy. |
| IAM scoped to actual resources and actions | PASS | review-report-r1.md. EMR delete limited to curated, graph and reports (I-8 item 2); loader limited to its tables (item 5); the EMR tag removed from the api group (item 4). The remaining wildcards have no resource-level support in AWS and are listed in the README. |
| Buckets and databases not public | PASS | Every bucket blocks public access and denies non-TLS requests; no ingress rule uses a CIDR; Neptune is in private data subnets. |
| Default capacity bounded | PASS | Both toggles off by default. EMR 1 primary plus at most 4 scaled units, auto-termination after 30 idle minutes; ECS maximum 4 tasks, desired 0. |
| Secrets not in source or plan output | PASS | Two empty Secrets Manager containers, no secret version. The budget email comes only from the human's shell and is masked in the plan. Scans of every file to commit found no email and no account ID. |
| Human reviews and signs the plan | PASS | Signed below. |
| Code reviewer approves | PASS | review-report-r1.md |

## Plan sign-off
The human ran both plans with `scholarchain-ro` against the bootstrap state bucket. The orchestrator recomputed both checksums and they matched.

| Plan | Add / change / destroy | sha256 |
|---|---|---|
| Toggles off (`analytics_enabled=false`, `runtime_enabled=false`) | 160 / 0 / 0 | `da17557b…` |
| Both on | 193 / 0 / 0 | `b2ad5cbd…` |

Signed: Andres Popoca, 2026-11-19. These plans are not applied. The first apply (Phase 14) uses a fresh plan, compared against these, because Phase 13 may still change the configuration (I-14).

## What was applied
Only the bootstrap stack, by the human with the admin profile on 2026-11-19: one S3 state bucket, 7 resources added, 0 changed, 0 destroyed. Versioned, SSE-S3, public access blocked, TLS-only, `prevent_destroy`. Its local state file is gitignored.

## Repair round
- **repair-01** (I-8):
  - cleanup keeps the reports and logs buckets by default, in a separate evidence module, and deletes them only with an archive manifest;
  - EMR may delete objects in the buckets it writes;
  - cleanup applies only plans it has shown;
  - the EMR tag is removed from the api security group, and the loader may write only its own tables;
  - one value per port;
  - thresholds are variables;
  - README counts and cost corrected;
  - bootstrap lock file regenerated;
  - the emulator apply refuses inside an agent session;
  - `umask 077` in `plan.sh`;
  - a TLS deny on the DLQs.
- **The emulator files were rewritten for AWS Emulator** (I-2), after wave 1 had assumed LocalStack.

## Decision
ACCEPTED after repair-01

Ratification statement: I ratify the Phase 12 Terraform configuration and scripts as committed with this record, and I sign the two plan checksums above. I accept the decisions in decisions.md, the deferred findings (I-9, I-15) and the remaining risks below. Nothing beyond the bootstrap bucket is applied.

## Deviations and refinements
- **Phase 12 ran before Phases 7 to 10** (T1). Table, service and queue shapes come from the spec and are variables, so those phases change values, not structure.
- **Hourly resources are behind two toggles, both off by default** (T3). The course environment is ephemeral: deletion protection is off for DynamoDB and Neptune, and the final snapshot is skipped (T11, I-11).
- **AWS-managed encryption keys, no customer-managed KMS key** (T5). EMR encryption in transit and on local disk is off, as a stated gap (I-7).
- **Seven buckets, one per purpose** (I-5), with logs and reports in a separate evidence module.
- **Deploy, rollback, smoke-test and run-bounded-pipeline scripts are Phase 13** (T13).
- **Prices are estimates from memory** (I-6). Real cost is measured from Cost Explorer and the budget after each run, before and after credits.

## Process notes
- The two plans were run by the human, not the agent, so the budget email never entered an agent session.
- `terraform fmt` on infra-engineer's own files counts as a tool (I-13).
- Stop-hook refusals naming `modules/spark/**` were Phase 6's work in progress. Under T1 this session ran no sbt (I-13).
- The planning session wrote decisions.md and this file, read the bootstrap stack, and scanned the files to commit. It wrote no agent-owned path.

## Remaining risk
- **`cleanup.sh` has never run.** Its targeted-destroy design is verified by reading only. The first cleanup is watched step by step.
- **The evidence buckets keep their 30-day expiry** (I-15). Evidence goes into `docs/agent-runs/**` before cleanup, and the DynamoDB rows grading needs are exported first.
- **The emulator files have not run against AWS Emulator yet.** The emulator is not installed. Its support for each module is partly assumed (I-2).
- **CloudTrail cost:** the trail is free only if it is the account's first. The human checks with `aws cloudtrail describe-trails` before the first apply (I-9).
- **The loader's table list is an assumption** until Phase 7 confirms it.
- **Deferred:** `GetSecretValue` on the api task role (Phase 10), and notes 3, 4 and 6 of review-report-r1.md (Phase 13).

## Accepted commit
See commit.txt.

**Accepted commit (as recorded in commit.txt):** aa5e784cd05f35b8b6040ca55f55c9e97d6f0401
