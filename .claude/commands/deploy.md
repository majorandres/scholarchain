---
description: Route a human-approved ScholarChain deployment to deploy-engineer through the orchestrator, with the Phase 14 gates and the decision F human steps
argument-hint: <environment>
disable-model-invocation: true
---

Deployment request for environment: $ARGUMENTS

You are the orchestrator. Do not deploy, run scripts, or verify anything inline. This command
grants no tools. Every tool call stays under the routed agent's own `tools` field, the
permission rules, and the hooks.

**Responsible agent:** deploy-engineer (lifecycle stage 15, spec Phase 14). Route the work
order to it. deploy-engineer never authors or edits Terraform, scripts, workflows, or
application source.

## Gate 0: human approval (check this before routing)

Stop and ask the human if any item below is missing. Do not infer one.

1. The exact commit SHA to deploy.
2. The approved Terraform plan checksum. The human has reviewed the add, change, and destroy
   counts, any stateful replacement, IAM changes, and the cost estimate.
3. The target AWS account, Region, and environment, confirmed by the human.
4. The cost bounds, confirmed by the human.
5. The approved source-controlled scripts for this run, from `scripts/` at that commit.
6. A statement that there is no unexplained destroy or replacement.

## Work order for deploy-engineer

Paste the six approval items verbatim, then ask deploy-engineer to:

1. Preflight: refuse a dirty working tree. Confirm that HEAD equals the approved SHA and
   that the plan checksum matches.
2. Record the commit SHA, plan checksum, account, Region, and environment.
3. Run only the approved scripts that need no AWS write credentials.
4. For every AWS-write step (Terraform apply, image push, service update), return
   `BLOCKED-ON` human with the exact approved command. Decision F applies: agents hold only
   `scholarchain-ro`.
5. After the human reports each AWS-write step done, verify it read-only: image digests
   against the commit, task revisions, health and readiness, and alarms. Then run
   `scripts/smoke-test.sh`. Bound every wait with a timeout.
6. On failure, collect evidence first. Then follow `/rollback` for this deployment run.
7. Write the deployment report under `reports/deployments/`.

## Human steps (decision F; BLOCKED-ON human)

- `terraform apply` of the approved plan, with the admin profile, in a separate terminal.
- Any image push, service update, or other AWS write that the approved scripts need.
- Telling the orchestrator that each step finished, so that deploy-engineer can verify it.

## Gate 1: completion (spec Phase 14)

- Services are healthy and ready.
- Deployed image digests match the commit.
- The smoke query returns an evidence-backed response.
- No critical alarm remains active.
- The deployment report exists under `reports/deployments/`. The orchestrator archives the
  agent's final report under `docs/agent-runs/phase-NN/`.

documentation-engineer later updates the release manifest from that report. deploy-engineer
never writes the manifest.
