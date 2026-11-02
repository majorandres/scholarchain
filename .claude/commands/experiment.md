---
description: Route a controlled ScholarChain elasticity, load, retrieval, or failure experiment to experiment-engineer through the orchestrator, from a committed manifest with human-executed AWS steps
argument-hint: <experiment id> <manifest path>
disable-model-invocation: true
---

Experiment request: $ARGUMENTS

You are the orchestrator. Do not run experiments inline. This command grants no tools.

**Responsible agent:** experiment-engineer (lifecycle stage 16, spec Phases 15 and 16 runs).
It owns `experiments/**` and `load-tests/**`, and it never alters production algorithms to
improve reported results. documentation-engineer writes the results up later, from frozen
raw outputs.

## Gate 0: human approval

Stop and ask the human if any item below is missing.

1. The experiment ID (Phase 15 A to F) and its committed YAML or JSON manifest.
2. The commit SHA, dataset snapshot, configuration, and resource limits: EMR capacity
   bounds, ECS maximums, concurrency levels, and LLM token and concurrency budgets.
3. The account, Region, environment, and cost bound.
4. For experiment F, the specific safe failure to inject. It is never a destructive incident
   in a live shared course account.

## Work order for experiment-engineer

1. Confirm a clean tree at the approved SHA and an unchanged committed manifest.
2. Prepare the exact `scripts/run-experiment.sh` invocation, or the manifest-driven
   equivalent.
3. Return `BLOCKED-ON` human for every AWS write: job submission, scaling-policy changes,
   queue seeding, load generation against cloud endpoints, and failure injection
   (decision F).
4. Collect metrics read-only with `scholarchain-ro`, using synchronized timestamps. Raw
   metrics are immutable after collection. Never tune the implementation during a run, and
   never discard failed runs.
5. Record the commit SHA, dataset snapshot, configuration, resource limits, start and end
   time, Region, and run IDs. Produce plots and tables from scripts.

## Human steps (decision F; BLOCKED-ON human)

- Every AWS-write step above, run with the admin profile in a separate terminal.
- Approving concurrency or capacity above the manifest, with a cost estimate.

## Gate 1: completion (spec Phase 15)

At least one scale-out and one scale-in event are shown where the experiment requires them.
Raw data is preserved. Costs and limits are stated. Failures are reported, not edited out.
The orchestrator archives the report under `docs/agent-runs/phase-NN/`.
