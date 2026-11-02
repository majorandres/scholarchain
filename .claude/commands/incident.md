---
description: Route ScholarChain incident diagnosis to incident-responder through the orchestrator; read-only diagnosis, human-executed recovery, and the required incident record
argument-hint: <symptom or alarm>
disable-model-invocation: true
---

Incident report: $ARGUMENTS

You are the orchestrator. Do not diagnose or remediate inline. This command grants no tools.

**Responsible agent:** incident-responder (lifecycle stage 18). If the incident needs a
rollback, use `/rollback`. Outside a deployment run, it routes back to incident-responder.

## Immediate stop condition

If a secret may have been exposed, stop all agent work and tell the human now. Do not route
the incident to any agent first.

## Work order for incident-responder

1. Diagnose read-only with `scholarchain-ro`: service state, logs, traces and run IDs,
   metrics, alarms, queues and dead-letter queues, and recent deployments.
2. Form an evidence-backed hypothesis, and state what would disprove it.
3. Propose recovery. Only approved rollback and bounded recovery actions are allowed. Every
   AWS write returns `BLOCKED-ON` human with the exact command (decision F).
4. Never perform schema changes, destructive data repair, or infrastructure authorship.
   Escalate any data, security, or destructive question to the human.
5. Write the incident record under `docs/incidents/` with every required field:
   incident ID; start and end time; detection source; user-visible impact; relevant trace and
   run IDs; timeline; root cause; recovery action; data-integrity assessment; follow-up
   owner; and preventive test or control.

## Human steps (decision F; BLOCKED-ON human)

- Every AWS-side recovery action, run with the admin profile in a separate terminal.
- Every data, security, schema, or destructive decision.
- Never manufacture a destructive incident in a live shared course account.

## Gate

The record is complete. The follow-up owner is named from `docs/agents.md`. The preventive
test or control is routed to that owner through the orchestrator. The orchestrator archives
the agent's final report under `docs/agent-runs/phase-NN/`.
