---
description: Route a ScholarChain rollback under the ratified split (deploy-engineer inside an active deployment run, incident-responder otherwise); the human executes the AWS-side rollback
argument-hint: <environment> <reason>
disable-model-invocation: true
---

Rollback request: $ARGUMENTS

You are the orchestrator. Do not roll back, run scripts, or call AWS inline. This command
grants no tools.

## Routing (decision 2, ratified at the phase-01 Group 2 review)

- **Inside an active deployment run.** The rollback is part of a `/deploy` run that has not
  finished: its deployment report is not final, and the failure arose during that run's
  gates. Route to **deploy-engineer** (lifecycle stage 15).
- **Outside a deployment run.** Any other case: an alarm, a regression found later, or a
  user report. Route to **incident-responder** (lifecycle stage 18). It also opens or
  updates the incident record under `docs/incidents/`.
- **Unclear.** Ask the human which case applies. Do not guess.

## Gate 0: human approval

The human confirms the environment, account, and Region; the target revision or image
digest to restore; and that the approved rollback path is `scripts/rollback.sh` at the
deployed commit, or the documented equivalent. Anything beyond the approved rollback script
needs a separate explicit human decision.

## Work order for the routed agent

1. Collect evidence first: current revisions, image digests, health, alarms, and the
   relevant trace and run IDs. Use read-only calls with `scholarchain-ro`.
2. Prepare the exact approved rollback command and the expected end state.
3. Return `BLOCKED-ON` human for the AWS-side rollback (decision F).
4. After the human reports it done, verify read-only that the target revision is live,
   health and readiness pass, `scripts/smoke-test.sh` passes, and no critical alarm remains.
5. Report. deploy-engineer writes to `reports/deployments/`. incident-responder writes to
   `docs/incidents/`.

## Limits on autonomous action

- No destructive data repair, no schema change, no Terraform authoring, no cleanup.
- No action outside the approved rollback script or its documented equivalent.
- Data, security, or destructive findings stop the agent and go to the human.

## Human steps (decision F; BLOCKED-ON human)

- Run the AWS-side rollback with the admin profile in a separate terminal.
- Approve any step beyond the approved rollback script.

## Gate 1: completion

The prior revision is live and healthy, smoke tests pass, and no critical alarm remains. The
report is archived. Before anyone deploys again, incident-responder records the cause, a
follow-up owner, and a preventive test or control.
