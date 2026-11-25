# Phase 14 — Apply and deploy through human approval

Work order: the course specification's Phase 14 text (README.md "Phase 14"), quoted verbatim below. It is followed by the ScholarChain decisions AP1 to AP11, which refine the spec text and take precedence where the two differ.

Phases 0 to 13 are accepted (their `human-gate.md`). This is the first `terraform apply` of the course environment. The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`) applies; this phase meets its condition A1 (AP7).

Spec, before starting:
- Human verifies the Terraform plan checksum.
- Human confirms the target AWS account and Region.
- Human confirms cost bounds.
- Human confirms no unexplained destroy or replacement.
- Human approves the documented deployment command and approved Terraform apply path.

```text
Use the deploy-engineer agent to deploy the exact approved ScholarChain commit and Terraform plan to the approved course environment.

Requirements:
- Refuse a dirty working tree.
- Record commit SHA, plan checksum, target account, Region, and environment.
- Execute only approved source-controlled deployment scripts.
- Do not edit Terraform, scripts, or application source.
- Wait for service stabilization with a bounded timeout.
- Verify deployed image digests and task revisions.
- Run smoke-test.sh.
- On failure, collect evidence and follow the approved rollback policy.
- Do not perform destructive data repair.
- Return a deployment report with outputs, health status, smoke results, revisions, alarms, and any rollback action.
```

Spec gate:
- Services are healthy and ready.
- Deployed image digests match the commit.
- Smoke query returns an evidence-backed response using bounded fixtures or loaded sample data.
- No critical alarm remains active.
- Deployment report is archived.

## Reconcile first
Before step 1, the orchestrator reads `phase-12/` and `phase-13/` (gates, decisions, final reports), `scripts/plan.sh`, `deploy.sh`, `smoke-test.sh`, `rollback.sh`, `run-bounded-pipeline.sh` and `cleanup.sh` (their headers and `--help`), the README reproduction section, `infra/terraform/README.md`, and `.claude/commands/deploy.md`, `rollback.md` and `run-pipeline.md`. It writes in `orchestrator-notes.md`:
- the deploy order Phase 13 documented (one plan, or the two-step deploy of U4) and the exact commands;
- how the Neptune load and the embedding run on AWS (loader task, `EmbedMain`), as Phase 13 documented them;
- which identity signs `smoke-test.sh --aws` and whether `scholarchain-ro` may invoke the API (Phase 13 U6);
- the small real-DBLP slice for AP7 and its manifest.

Where this prompt and the repository differ, the repository wins, and the difference goes in the notes. A difference that changes an AWS write, IAM or cost stops for the human.

## Decisions
- **AP1. Who does what (decision F).**
  - **The human**, in a separate plain terminal with the admin profile: `plan.sh`, every `deploy.sh` step (image push, `terraform apply` of the saved plan), putting the secret values (AP4), `run-bounded-pipeline.sh`, the load and embedding runs, any `rollback.sh`, and the toggles off at the end.
  - **deploy-engineer:** checks the approval items, prepares each exact command, returns `BLOCKED-ON` human for it, and after the human reports it done, verifies it read-only with `scholarchain-ro`: Terraform outputs, image digests, task-definition revisions, ECS service state, `/healthz` and `/readyz`, alarms. It runs `smoke-test.sh` if the read-only identity may invoke the API; otherwise the human runs it and pastes the output. It writes the deployment report.
  - **experiment-engineer:** the small real-DBLP run of AP7, through `/run-pipeline`, with the same pattern.
  - This phase is interactive. Every wait is bounded.
- **AP2. Starting state.** HEAD is the Phase 13 `approvedCommit` commit (Phase 13 J12), a child of the accepted commit, pushed, with a clean tree (`deploy.sh` refuses otherwise). `deploy.sh`, `plan.sh --require-clean` and the pipeline check untracked files too, so the human listed `docs/agent-runs/phase-14` to `phase-17` in `.git/info/exclude` (Phase 13 J11): files the orchestrator writes in `phase-14/` do not make the tree dirty, and `git status` does not show them. Any other untracked or changed path does; the orchestrator stops and the human decides. No commit is made between a plan and its deploy (`deploy.sh` refuses a record not at HEAD). Phase 13 J8, J13 and `final-report.md` sections 5 and 6 (the AP7 command sequence, N1, N8) apply. Before step 1, the human reports: the month's billed total, no leftover Neptune cluster or snapshot, and the CloudTrail trail (Phase 12 I-9).
- **AP3. Plans and approval (spec "before starting", Phase 12 I-14).**
  - Every apply uses a plan made by `plan.sh` in this phase at HEAD. No plan from an earlier phase is reused.
  - For each plan, the human reads the `PLAN-SUMMARY` (add, change and destroy counts, any replacement of a stateful resource, IAM changes) against the Phase 13 gate's plans, confirms the account ("matches the bootstrap state bucket: yes") and Region `us-east-1`, and types the plan's sha256 into `deploy.sh --approved-sha256`. Any destroy or stateful replacement stops the phase.
  - The approvals go into `human-approvals.md`: plan record name, sha256, counts, the cost bound, and the time.
- **AP4. Secret values.** The Anthropic and Voyage secrets exist in Secrets Manager after the first apply, empty. The human puts each value once, in a plain shell where the key is read with `read -rs`, never on a command line, never in shell history and never in a Claude session (for example through `--secret-string file://` from a temporary file with mode 0600 that is removed right after). The agents only confirm that a version exists (`describe-secret`), never read the value.
- **AP5. Order.**
  1. Base plan with both toggles off (buckets, tables, ECR, IAM, S3 Vectors, queues, observability, budget): approve, apply. About $0 per hour.
  1b. The AWS-tagged storage suite left by Phase 11 (G8): the human runs `SCHOLARCHAIN_AWS_IT=1 AWS_PROFILE=<admin profile> sbt storageAwsIt` in the plain shell. It writes a handful of `it-` items and removes only those. The output is saved; a failure goes to storage-engineer as a Phase 14 finding.
  2. Secret values (AP4).
  3. `package.sh` at HEAD, then the runtime plan with `runtime_enabled` and `analytics_enabled` on: approve, then `deploy.sh` (push the images, apply, wait for stable services). If Phase 13 documented a different split, follow it.
  4. Read-only verification (AP6).
  5. The small real-DBLP run, the Neptune load and a small embedding (AP7).
  6. `smoke-test.sh --aws` (AP8).
  7. The deployment report (AP10) and the toggle decision (AP9).
- **AP6. Verification.** Each ECS service is stable with its desired count running, within the timeout `deploy.sh` uses. The image digest of each running task equals the digest pushed for the 12-character tag of HEAD in `package-record.json`. The task-definition revisions are recorded. `/readyz` is 200, or names only the reason expected before data is loaded. No CloudWatch alarm is in ALARM.
- **AP7. Loaded sample data: the small real-DBLP run (instructor condition A1).** The smoke query needs data. Before the 10k run, a small real slice runs end to end on AWS: EMR Hadoop and Spark through `run-bounded-pipeline.sh`, the Neptune bulk load, a few hundred `voyage-4-lite` vectors in S3 Vectors (counted toward Phase 15's 10,000 total), and the DynamoDB run records. The manifest is committed. Record the run ID, counts, rejects, duration and cost. EMR terminates when the run ends (auto-termination or the analytics toggle).
- **AP8. Smoke test.** `smoke-test.sh --aws` against the API Gateway URL, with the checks of Phase 13 U6: health and readiness 200, one sync query about a researcher in the small slice that returns an evidence-backed answer, an evidence lookup for one cited claim, an idempotent replay, and `400 INVALID_JSON` with a trace ID. The answer's limits note reports no stale vectors excluded (Phase 11 G5); if it does, the semantic context was empty and the run goes to rag-engineer as a finding. The output is saved. A model or Voyage call here costs cents.
- **AP9. Failure and rollback.** On any failure: collect evidence first (service events, stopped-task reasons, logs for the failing window, the smoke output), then:
  - a failed new revision of an existing service: the human runs `rollback.sh` to the revision in the previous `deploy-record.json`;
  - this first deploy has no earlier revision, so a failed first deploy is stopped by setting the services' desired count to 0 or turning `runtime_enabled` off through a new approved plan, and the defect goes to its owner as a Phase 14 finding;
  - no data repair, no deletion of a table, bucket, index or graph, and no apply outside a saved, approved plan.
- **AP10. Deployment report.** deploy-engineer writes `reports/deployments/<date>-course.md`: commit SHA, plan record names and sha256 values, account check (yes or no, never the number), Region, environment, Terraform outputs with the account ID redacted, image digests and revisions, service health, the AP7 run, smoke results, alarms, any rollback, and the time and estimated cost of each resource turned on. The orchestrator copies it into `docs/agent-runs/phase-14/`.
- **AP11. Toggles and cost.** The cost bound for this phase is $3. At the end, the human turns `analytics_enabled` off. `runtime_enabled` stays on only if Phase 15's 10k run starts within about 3 hours; otherwise it goes off through an approved plan, and Phase 15 turns it back on. Neptune, NAT and Fargate together cost about $0.19 per hour; with EMR running, about $0.55 per hour.

## Rules
- Agents hold only `scholarchain-ro`. No agent runs `terraform apply` or `destroy`, an image push, a secret write or any other AWS write.
- No agent reads, prints or logs `ANTHROPIC_API_KEY`, `VOYAGE_API_KEY` or a secret value.
- No change to Terraform, scripts, application source, tests, prompts or constitutional files. A defect found in them stops the phase for the human.
- No account ID, email address or key in any report, log or record. The account ID appears as `<account-id>`.
- Files change only through Write or Edit.
- **Report file lists:** each `FILES CREATED` and `FILES MODIFIED` entry is a full repo-relative path, with no `...` shorthand and no `target/` paths. Build outputs and logs go under a separate `OUTPUTS` heading.
- Commit nothing.

## Evidence
- `human-approvals.md` (AP3) and `cost-log.md` (billed total before, estimate, toggles after).
- Reports: `agent-report-<agent>-<step>.md`.
- `reports/deployments/<date>-course.md`, copied here.
- `evidence/` via `archive-evidence.sh`: the plan records and checksums, `package-record.json`, `deploy-record.json`, `pipeline-record.json` of the AP7 run, and the smoke-test output, redacted.
- `final-report.md`: the spec gate one item at a time with its evidence, the AP7 run, any finding with its owner, and what was left running.
- Stop at the human gate.
