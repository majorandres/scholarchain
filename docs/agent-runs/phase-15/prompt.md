# Phase 15 — Run the data pipeline and elasticity experiments

Work order: the course specification's Phase 15 text (README.md "Phase 15"), quoted verbatim below. It is followed by the ScholarChain decisions L1 to L14, which refine the spec text and take precedence where the two differ.

Phases 0 to 14 are accepted (their `human-gate.md`). The deployment of Phase 14 is running. The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`, A1 to A11) applies and changes experiments A and B (L3).

```text
Use the experiment-engineer agent to execute approved ScholarChain data and elasticity experiments without modifying production algorithms.

Experiment A: Hadoop and Spark baseline
- Run the bounded corpus at minimum EMR capacity.
- Record input records, output records, task counts, duration, shuffle, failures, and estimated cost.

Experiment B: Hadoop and Spark burst
- Run a larger manifest or higher partition count.
- Observe EMR managed scaling or the approved instance-fleet response.
- Record requested, provisioned, and released capacity over time.

Experiment C: embedding backlog
- Enqueue a controlled number of text chunks.
- Observe SQS queue depth, embedding-worker task count, throughput, retry count, and drain time.

Experiment D: query load
- Run at least four concurrency levels such as 1, 10, 50, and 100 concurrent clients, adjusted for budget.
- Measure p50, p95, p99 latency, throughput, error rate, ECS task count, CPU, memory, Neptune latency, DynamoDB throttles, vector-query latency, and LLM latency.

Experiment E: retrieval modes
- Compare graph-only, S3-Vectors-only, and fused retrieval.
- If OpenSearch is implemented, compare the hot or hybrid tier as a fourth mode.

Experiment F: failure and recovery
- Trigger one safe failure such as a worker termination, transient downstream failure, or poison message.
- Show retry, dead-letter, idempotency, and recovery behavior.

Rules:
- Every experiment has a committed YAML or JSON manifest.
- Raw metrics are immutable after collection.
- Derived plots and tables are reproducible from scripts.
- Record commit SHA, dataset snapshot, configuration, resource limits, start and end time, Region, and run IDs.
- Never silently discard failed runs.
- Do not tune the implementation during a run and report the result as one experiment.

Produce raw data, plots, a results summary, and a limitations section.
```

Spec scaling rules (the table under Phase 15) and spec gate:
- At least one scale-out and one scale-in event are shown.
- Metrics use synchronized timestamps.
- Raw experiment data is preserved.
- Costs and limits are stated.
- Failures are reported, not edited out of existence.

## Reconcile first
Before the first run, the orchestrator reads `phase-13/` and `phase-14/` (gates, final reports, `deploy-record.json`), `experiments/manifest.schema.json` and the committed manifests A to F, the scripts `run-bounded-pipeline.sh`, `run-experiment.sh`, `smoke-test.sh`, `archive-evidence.sh` and `cleanup.sh`, the load client under `load-tests/`, `infra/terraform/README.md` (cost table), and `.claude/commands/run-pipeline.md` and `experiment.md`. It confirms, and writes in `orchestrator-notes.md`:
- whether a deployed service consumes the embedding queue (L7);
- that the `retrievalMode` request field from Phase 13 is deployed (L9);
- how a fixed EMR size is set for experiment B (L3), and whether that needs a new Terraform plan;
- the price per hour of each resource from the Phase 13 cost table.

Where this prompt and the repository differ, the repository wins, and the difference goes in the notes. A difference that changes cost, an AWS write or the instructor's conditions stops for the human.

## Decisions
- **L1. Who does what (decision F).**
  - **The human** runs every AWS write in a separate plain terminal: each `run-bounded-pipeline.sh` and `run-experiment.sh` that writes, the load client against the deployed API, queue seeding and purging, the failure injection, Terraform plan and apply, `archive-evidence.sh` when it reads AWS, and `cleanup.sh`.
  - **experiment-engineer** prepares each exact command line from the committed manifest, returns `BLOCKED-ON` human for it, and after the human reports it done, collects metrics read-only with `scholarchain-ro` (CloudWatch `get-metric-data`, EMR, ECS, SQS, Step Functions and DynamoDB describe and list calls), then writes the raw files, the derived tables and plots, and the summaries.
  - **incident-responder** writes the experiment F incident report under `docs/incidents/` (L10).
  - This phase is interactive, not overnight: the human is at the keyboard for each step.
- **L2. Manifests.** Only the committed manifests run, each unchanged (`run-experiment.sh` checks this). A change found necessary (a size, a count, a duration) is made by experiment-engineer in the manifest, committed by the human with the reason, and then run as a new run ID. Nothing is tuned during a run.
- **L3. Experiments A and B under the instructor's conditions.**
  - **The small real-DBLP run (A1)** ran in Phase 14 (AP7) as the smoke test's loaded data. Its record is evidence for this phase; it is not run again.
  - **A, the 10k-work baseline:** at minimum EMR capacity. Record what the spec lists, plus the per-stage times and YARN and CloudWatch resource use (A3). If managed scaling acts during the run, record the capacity over time; it is extra evidence.
  - **B, resource scaling at 50k works (A6):** the same 50k input, the same jars and the same configuration on two fixed cluster sizes that differ meaningfully (for example 2 and 4 core nodes). Managed scaling is off or pinned (minimum equal to maximum) for both, as the manifest states. Record time, utilization and cost on each size and the limits of comparing only two sizes. It is reported as resource scaling, not automatic elasticity.
  - Both the 10k and the 50k runs go through Neptune, DynamoDB, S3 Vectors and the HTTP service (A2), with enrichment coverage per source reported for each run (A4).
- **L4. Vectors (A5).** At most 10,000 real `voyage-4-lite` vectors in total across all runs, split between runs by the manifests. Record the count, the embedding method, the ingestion result and a retrieval check per run. The embedding ledger gives the Voyage cost.
- **L5. Synchronized timestamps.** Every record and raw file uses UTC ISO-8601. At the start of each window, experiment-engineer records the host clock against the `Date` header of an AWS response, and the offset goes in the run record. CloudWatch queries use the same UTC window and a period of 60 s or less.
- **L6. Raw data.** Raw outputs go to `experiments/results/phase-15/<experiment>/<run-id>/raw/`, and a `SHA256SUMS` is written right after collection. Raw files are never edited afterwards. Derived tables and PNG plots are made by scripts under `experiments/` (Python 3 standard library and the installed matplotlib, or `jq`), from the raw files only. Failed and aborted runs keep their folder and are listed in the summary with their status.
- **L7. Experiment C, embedding backlog.**
  - **If a deployed service consumes the embedding queue** (reconcile): seed a controlled number of chunks (from the manifest, within L4's total), and record the queue depth, the worker desired and running count, throughput, retries, dead-letter count and drain time.
  - **If none does:** C runs as a scaling-policy test, stated as such: the human sends a controlled number of placeholder messages to the queue, the queue-tracking policy scales the worker service out to its maximum, the human purges the queue, and it scales back in. Record the queue depth and the desired and running counts over time. Throughput and drain time are "not measured: no queue consumer". Workers that start with nothing to consume are expected, and their logs are kept. Whatever command Phase 13 gave the worker service (its README says), the S3 Vectors count and the Voyage token ledger are recorded before and after C. A rise in the vector count stops C, and the human sets the worker's desired count to 0.
  - Either way, C gives a scale-out and a scale-in event that does not depend on load reaching a CPU threshold.
- **L8. Experiment D, query load.**
  - Concurrency levels 1, 10, 50 and 100 unless the manifest lowers them with its reason. Each level runs for a fixed number of requests or a fixed duration from the manifest, with a fixed question set drawn from `benchmark-v1.jsonl`, through API Gateway with signed requests.
  - Record what the spec lists. 429 OVERLOADED and 503 responses are results, not failures to hide: admission is bounded (Phase 10), and the error rate per level is reported.
  - The api service scales on CPU. Answers mostly wait on the model, so CPU may not reach the target. If no scale-out happens, that is reported with the CPU series, and L7 provides the required scale events. The target is not lowered during the experiment.
  - Neptune `db.t4g.medium` may run above its CPU baseline under load. The T4g surcharge for that goes in the cost record.
- **L9. Experiment E, retrieval modes.** Phase 13 adds an optional `retrievalMode` field (`graph`, `vector`, `fused`) to `POST /v1/query`. Run the same question set in each mode through the deployed API, one run ID per mode, with a distinct idempotency key per request, and record the retrieved items, the verifier verdicts and the final answers for Phase 16's metrics. Abstentions in the single-source modes are results. If the field did not land in Phase 13, E is "not run live: no mode setting", and Phase 16 measures the modes offline. OpenSearch is "not implemented".
- **L10. Experiment F, failure and recovery.** The safe failure: the human stops one running api task (`aws ecs stop-task`) during a light async load. Record when ECS starts the replacement, when readiness returns, what happens to the in-flight jobs (JOB_ABANDONED), and what an idempotent replay of an affected request returns. That replay behavior is a known limit (Phase 10 G3): report it as observed. incident-responder writes the incident report with every field the spec's "Incident and rollback requirements" lists. Nothing destructive, and no data store is touched.
- **L11. Cost control (A10).**
  - Before each window, the human reads the month's billed total and reports the number. A window starts only if the billed total plus the window's estimate stays under $20, which keeps $5 for the demo window and margin.
  - Each run record gives its resources, hours, the Phase 13 prices, and the model and embedding token costs from the ledgers. These are labelled estimated. The billed amounts are added at the Phase 16 gate.
  - EMR is off (analytics toggle) whenever no pipeline step is running. The runtime toggle is off overnight. A forgotten window costs about $0.45 per hour.
- **L12. Order and windows.**
  - **Window 1 (right after Phase 14, while the runtime is still on if possible):** A (10k): pipeline, Neptune load, vectors, queries. EMR off afterwards. Runtime off if the next window is more than about 3 hours away.
  - **Window 2:** B on the first size, then on the second; load the 50k graph; vectors; C; D; E; F.
  - **Window 3, the demo window (Phase 17 Z8):** right after window 2, before cleanup, the human records the demonstration segments that need the live stack.
  - **Then:** `archive-evidence.sh`, the resource inventory, `cleanup.sh`, the second inventory.
- **L13. Results.** experiment-engineer writes `experiments/results/phase-15/summary.md`: per experiment, the run IDs, what was measured (tables and plots linked to raw files), the scale events with timestamps, costs, failures, and a limitations section (two EMR sizes only, the scaled-down data, the L7 and L9 outcomes, the single region and account). Measured facts and interpretation are kept apart.
- **L14. Evidence and secrets.** `archive-evidence.sh` copies the records and raw data into `docs/agent-runs/phase-15/evidence/` with the account ID replaced by `<account-id>`. No key, email address or account ID in any raw file, plot, log or summary. Screenshots are not evidence here.

## Steps
Each step is: experiment-engineer prepares, the human runs, experiment-engineer collects and writes. Every wait is bounded.
1. Reconcile; the clock offset (L5); the human reports the billed total (L11).
2. A (L3).
3. Window 2: B (two sizes), the 50k load and vectors, C, D, E, F (L7 to L10).
4. The demo window (L12).
5. Archive, inventories, cleanup (L12, L14).
6. The summary (L13), then code-reviewer reads the summary, the scripts and the raw files: numbers against raw data, failed runs present, timestamps consistent, A1 to A10 met or stated as not met. Saved as `review-report.md`. One repair round if REQUEST_CHANGES.

## Rules
- No change to production code, tests, prompts, Terraform or constitutional files. experiment-engineer writes only `experiments/**` and `load-tests/**`.
- Agents hold only `scholarchain-ro`. No agent runs an AWS write, the load client against the deployed API, or a model or embedding call.
- No agent reads, prints or logs `ANTHROPIC_API_KEY` or `VOYAGE_API_KEY`.
- Files change only through Write or Edit, except the outputs that scripts write.
- **Report file lists:** each `FILES CREATED` and `FILES MODIFIED` entry is a full repo-relative path, with no `...` shorthand and no `target/` paths. Build outputs and logs go under a separate `OUTPUTS` heading.
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-<step>.md`.
- `experiments/results/phase-15/` (raw, derived, `SHA256SUMS`, `summary.md`).
- `docs/agent-runs/phase-15/evidence/` (archived records, redacted).
- The incident report under `docs/incidents/`.
- `cost-log.md`: each window's billed total before it started, the estimate, and the resources turned off after it.
- `inventory-before.txt` and `inventory-after.txt`.
- `review-report.md`.
- `final-report.md`: per experiment, done or not done with the reason, the scale events, costs, failures, and the instructor's conditions A1 to A11 one by one.
- Stop at the human gate.
