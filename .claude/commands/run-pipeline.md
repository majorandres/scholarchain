---
description: Route a bounded ScholarChain Hadoop and Spark pipeline run to experiment-engineer through the orchestrator, using approved scripts and a committed manifest; the human submits EMR work
argument-hint: <manifest path> <environment>
disable-model-invocation: true
---

Bounded pipeline run request: $ARGUMENTS

You are the orchestrator. Do not run the pipeline inline. This command grants no tools.

**Responsible agent:** experiment-engineer (lifecycle stage 16; routing ratified in phase-01).
It runs only committed, approved manifests through approved scripts, normally
`scripts/run-bounded-pipeline.sh`. It never changes production algorithms.

## Gate 0: human approval

Stop and ask the human if any item below is missing.

1. The committed run manifest path and the commit SHA.
2. The dataset snapshot from the dataset manifest.
3. The bounded EMR capacity: minimum and maximum, and instance types. Scale-out beyond the
   bounded defaults needs a separate approval with a cost estimate.
4. The account, Region, environment, and cost bound.

## Work order for experiment-engineer

1. Confirm a clean tree at the approved SHA, and that the manifest is committed and
   unchanged.
2. Prepare the exact `scripts/run-bounded-pipeline.sh` invocation.
3. Return `BLOCKED-ON` human for the EMR submission and any S3 write (decision F).
4. After the human reports the run submitted, monitor read-only with `scholarchain-ro`:
   step state, counters, rejects, durations, and output locations. Bound every wait.
5. Record the commit SHA, dataset snapshot, configuration, run IDs, start and end time,
   Region, and output locations. Never discard a failed run silently. Raw results are
   immutable after collection.

## Human steps (decision F; BLOCKED-ON human)

- Submit the run (EMR cluster or steps, and S3 writes) with the admin profile in a separate
  terminal.
- Approve any capacity above the bounded defaults. Terminate EMR resources through the
  approved path.

## Gate 1: completion

The run manifest, counters, reject outputs, and output locations are recorded. Deterministic
output checks pass. The orchestrator archives the report under `docs/agent-runs/phase-NN/`.
