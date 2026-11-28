# Phase 15 — orchestrator notes (reconcile)

Started 2026-11-26 during the Thanksgiving prep (the human's approval in decisions.md). Read: phase-13 and
phase-14 gates and final reports, the Phase 14 deploy records, `infra/terraform/README.md` (cost table), the
runtime_compute variables, the services query code. The remaining reads (manifest schema, manifests A to F,
run-experiment.sh, load client) are part of experiment-engineer's manifest task and are added here when it reports.

## The four confirmations the prompt asks for

1. **Does a deployed service consume the embedding queue (L7)?** No.
   `infra/terraform/modules/runtime_compute/variables.tf:89-91, 143-161`: `worker-service` is the queue-scaled
   embedding worker (decision H1), desired 0, min 0, max 2, SQS backlog target tracking on `embedding-work`; "No
   module consumes that queue, so a task of this service runs a holding command that makes no model call"
   (command `echo 'worker-service: no queue consumer exists, no model call is made'; sleep 1800`). Embedding runs as
   a one-off worker task with a command override (Phase 14 K1). **So experiment C runs as the L7 scaling-policy
   test:** placeholder messages, scale out to the maximum, purge, scale in; throughput and drain time "not
   measured: no queue consumer". C supplies the spec's scale-out and scale-in events, because A and B are pinned
   (D3, D5) and D's CPU target may not be reached (L8).
2. **Is the `retrievalMode` field deployed (L9)?** Yes in the code:
   `modules/services/src/main/scala/org/scholarchain/services/QueryService.scala:51, 59, 124-126` (field accepted,
   validated, defaulting to `RetrievalMode.Default`). The Phase 14 deployed image (bc78a8f4c024) contains it. E runs
   live; a read-only check of a single mode request happens in window 2 before E.
3. **How a fixed EMR size is set for B (L3), and whether it needs a new plan:** a new `plan.sh --emr-core-nodes 2|4`
   flag (D3), routed to infra-engineer. Each size is its own analytics-on plan and apply, with EMR off in between.
   Details added when infra-engineer reports.
4. **Price per hour of each resource (README cost table, infra/terraform/README.md:119-125, and cost-log.md):**

| Resource | Price |
|---|---|
| EMR m5.xlarge node (EC2 $0.192 + EMR $0.048) | $0.24 per node-hour (prices from memory in the README; about $0.83 per run hour for 3 nodes with EBS and NAT) |
| NAT gateway plus its EIP | $0.045 + $0.005 per hour, plus $0.045 per GB |
| Neptune db.r6g.large (load windows, K31) | $0.3287 per hour (AWS Price List, verified) |
| Neptune db.t4g.medium | $0.093 per hour plus up to $0.30 per hour T4g surcharge |
| Neptune storage and I/O | $0.10 per GB-month; $0.20 per million I/O |
| ECS Fargate api (0.5 vCPU, 1 GB) | README row 124 (about $0.025 per hour per task, estimate) |
| API Gateway HTTP API | $1.00 per million requests |

## Differences between this prompt and the repository
- L8's note on Neptune `db.t4g.medium` under load: window 2 keeps db.r6g.large for the whole window (the Phase 15
  plan draft's recommendation; loads need it, K31). D therefore runs on db.r6g.large; recorded as a difference, no
  T4g surcharge.
- L3's B "higher partition count / managed scaling" spec text is replaced by A6's fixed sizes (the prompt says so).
- The spec gate's "at least one scale-out and one scale-in event" comes from C (L7), not from EMR.
- exp-b-burst.json (tier-main, managed scaling 2..4, m5.large) is replaced by exp-b-scale-2core and
  exp-b-scale-4core on tier-small (D3); L2's committed-manifest rule applies to the new files.

## Prep status (2026-11-26, end of the Thanksgiving prep)
All prep change sets approved by code-reviewer; the human's commit batch is human-batch-1.md.

Carried to the Phase 15 gate (open, none blocks the runs):
- storage-engineer: review-report-embed-cap.md finding 7 (a SUCCEEDED capped batch carries no cap note; the test
  named for it is weak); risk (a) skipped-after-stop units counted notReached, not skipped, when file order changes;
  risk (b) a failed call crossing the token cap does not name it in furtherStops.
- rag-engineer: README exit-1 row and EmbedMain scaladoc still say failed units are listed in the reject file
  (contradicts V-H17); the three recommendations from the read-only claim-verification answer (vector runId in
  SemanticHit, fail closed when the run filter is off, verifier name check) are not routed (the human's call;
  suggested for Phase 17).
- documentation-engineer (Phase 17 Part B): docs/service-limits.md:110 EMR core limit (now 4) and m5.large;
  docs/data-lineage.md:196 EmbedMain run without --max-units; the Part B list from the Part A merge.
- dataset-engineer: the manifest's "tier-tiny is NOT uploaded yet" line after the human's upload; the cause of the
  6/16/30 OpenAlex DOI mismatch (not investigated).
- infra-engineer: TF_CLI_ARGS / TF_CLI_ARGS_plan can inject -var for any root variable (pre-existing, review-report-d3
  round 2); EMR acceptance of a pinned policy min = max is verified only at the first B apply.
- experiment-engineer: the ECS, gate, marker and collection code of api-task-stop.sh and query-load.sh's exit-10
  branch have never run end to end (first live run is the test); the real abstention shape and the provider's
  spend-limit status are unverified (the Anthropic console cap and the c50 gate are the backstops); the runner's
  read-only calls use the admin profile (exp_init); scholarchain-ro's permission to list S3 Vectors metadata (E's
  visibility check) is unchecked; audit-row latency for the c50 gate is unverified (Scan permission verified).
- **Window-2 blocker found in window 1 (2026-11-26, preflight 1 check 6):** Service Quotas L-1216C47A (Running
  On-Demand Standard vCPUs, us-east-1) = 16. exp-b-scale-4core needs 5 x m5.xlarge = 20 vCPU, so its cluster would fail
  to reach 4 core nodes (or fail to start). The human's decision: request an increase to at least 20 (24 leaves room),
  an AWS write in the human's shell, well before window 2; approval time is not under our control.
  **CLEARED (2026-11-26, the human):** L-1216C47A raised to 24 vCPUs (approved). exp-b-scale-4core needs 20 (5 x
  m5.xlarge), exp-a and exp-b-scale-2core 12; both fit. A read-only check of the quota value goes into the window-2
  preflight.
- Vector-only mode in window 1 (the human, 2026-11-26): $R/a-retrieval-vector/requests-w0.tsv shows all 3 vector-only
  requests HTTP 200, answer_status SUCCEEDED, claims 0, error_code INSUFFICIENT_EVIDENCE; the fused ones VERIFIED x2 and
  PARTIALLY_SUPPORTED with 9-12 claims. Runtime.scala:301 skips graph retrieval in vector mode (the 0 ms retrieve);
  semantic search still runs. The human reads it as a deliberate abstention (collaboration questions need graph facts;
  A's paper units are title-only). To route after toggles-off (read-only): rag-engineer confirms the vector-mode path
  and abstention; experiment-engineer checks that E's question set has topic-style questions vector-only can answer, so
  E compares the modes fairly (the human's request).
- Window-2 runbook carry (2026-11-26, the human): use window 1's run_task with the no-task guard (stop at once on an
  empty or "None" task ARN; print only the short task ID); the log helper with the 3 h window and the 12-digit mask;
  index names with `-v1`; `list-vectors` with --max-items/--page-size, never --max-results; describe-cluster, never
  list-instance-groups; every preflight PASS as its own message; no main-checkout edits while a plan waits (W1-P).
- Spend guard reminder: the 10,000-vector total is a manifest-level control across runs (A 2,000; B 4,000 + 3,000;
  F up to 200; demo 300; Phase 14 500), not a code control.
