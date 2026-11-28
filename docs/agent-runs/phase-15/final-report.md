# Phase 15 — final report (orchestrator)

Phase 15, "Run the data pipeline and elasticity experiments", 2026-11-25 to 2026-11-28. Every AWS write was the
human's, in a plain shell with the admin profile. Agents held only `scholarchain-ro`. Evidence in this folder:
- `decisions.md` (planning, W1-*, W2-*, C1);
- `human-approvals.md` (every plan, preflight and deploy);
- `cost-log.md`;
- `runbook-window1.md` and `runbook-window2.md`;
- the agent reports (`agent-report-*.md`);
- `review-report.md` (REQUEST_CHANGES) and `review-report-2.md` (APPROVE).

The results summary is `experiments/results/phase-15/summary.md` (L13), saved by the human from the reviewed text.

Status: **every planned experiment that was not cut ran, and the L13 review passes (APPROVE after one repair round).
The human's gate decisions (decisions.md G1):**
- A10 is NOT MET on the strict basis;
- the raw-file links at the archive paths are accepted;
- the minor review findings go to Phase 17;
- cleanup is held.

**The archives are the human's last step before the gate.** Stopped at the human gate.

## 1. Experiments, done or not done

| Experiment | Status | Run IDs (UTC) | Result in one line | Failures kept |
|---|---|---|---|---|
| A, baseline (10k, window 1) | Done | `run-20261126T175609Z-fbe11ac9839e` | Pipeline 2,453 s on 2-core fixed EMR; Neptune load attempt 2 SUCCEEDED; 2,000 paper vectors | W1-K1 (managed-scaling policy rejected, failed first deploy); toggles-off-1 refused; load attempt 1 |
| B, 2-core (about 50k, window 2) | Done | `run-20261127T151033Z-69d41a627267` | Pipeline 3,467 s; Spark 1,966.2 s; EMR only, by decision W2-2 | none |
| B, 4-core | Done | `run-20261127T162519Z-69d41a627267` | Pipeline 2,069 s (1.68x); Spark 842.1 s (2.33x; HYPOTHESIS H1: executor slots 4 to 12) | the configurationHash rule (section 5, A6) |
| B load and vectors | Done | graph run `sc-run-v1-2966a78f…` | 8,306,611 vertices, 19,796,466 edges, verification 12/12; 4,000 profile and 3,000 paper vectors | paper embed exit 3 (391 overlap keys keep A's runId, by design) |
| C, embedding backlog (L7 scaling-policy test) | Done (run 2), with a manual purge | run 1 `run-20261127T191454Z-69d41a627267` (failed); run 2 `run-20261127T193336Z-60cd923344d3` | Scale-out to desired 2 in 4 m 25 s; the policy's own scale-in to 1 at 20:07:52Z and to 0 at 20:13:52Z | run 1 runner fault (fixed in 60cd923); run 2 runner failure, manual purge, scale-in observed by read-only polls |
| D, query load c1/c10/c50 | Done | `run-20261127T195349Z-60cd923344d3` | Load shedding: 204 application 429s and 20 API Gateway 429s; no API scale-out (CPU max 22%) | two HTTP 000 at c50 |
| D, c100 | Not run | — | Cut order (runbook-window2.md W2-4) | — |
| E, retrieval modes (2-repeat) | Done | `run-20261127T192158Z-69d41a627267` | Graph 32/32 VERIFIED; fused 17 VERIFIED, 14 PARTIALLY_SUPPORTED, 1 x 202; vector 19 PARTIALLY_SUPPORTED, 13 INSUFFICIENT_EVIDENCE | the 202 (SUCCEEDED later); 13 abstentions |
| E, 4-repeat | Not run | — | E-2rep chosen while window 2 tracked over estimate (cost-log.md) | — |
| F-api, api task stop (L10, Experiment F of record) | Done (attempt 2) | attempt 1 `run-20261128T032630Z-60cd923344d3` (failed); attempt 2 `run-20261128T033117Z-60cd923344d3` | Outage 34.0 s at the gateway (36.2 s to the first app readyz 200); 4 jobs in flight, 3 SUCCEEDED, 1 abandoned; incident INC-2026-11-28-F-API | attempt 1 gate block only in runner.log; all 844 job polls 403 (colon-path signing, HYPOTHESIS by elimination) |
| F, worker stop (exp-f-failure-recovery) | Not run | — | Cut order; it was the optional part next to F-api (decisions.md, F versus L10) | — |
| Demo and block C recording | Done | smoke records demo-p15-w2-1 to -3 | 2 VERIFIED, 1 PARTIALLY_SUPPORTED; first live Neptune graph read through /v1/graph | the first warm-up smoke after the Neptune start abstained on a 10 s graph timeout (cold start, probable) |

## 2. Scale events (resource levels that changed, with timestamps)
- EMR (A6 resource scaling, not automatic elasticity): B ran on fixed 2-core and 4-core clusters, each without a
  managed-scaling policy (W1-K1). Replaced in one apply at about 16:15Z on 2026-11-27.
- ECS worker-service (C, SQS target tracking, target 10):
  - seed end 19:34:49Z; desired 2 at 19:39:13.7Z; running 2 at about 19:39:52Z;
  - after the manual purge (about 19:51Z): AlarmLow at 20:07:52Z; desired 1 at 20:07:52-20:08:26Z; desired 0 at
    20:13:52-20:14:27Z; 0/0 at 20:14:37Z.
- ECS api (D): no scale-out. CPU stayed under the 60% target; the app's admission control shed the load instead.
- ECS api (F-api): ECS replaced the stopped task. Created 03:33:41Z, started 03:34:13Z, service steady 03:34:49Z.
- Neptune: stopped 19:59Z on 2026-11-27 (cluster stopped 20:03:07Z) and started about 03:10Z (available 03:20Z) on
  2026-11-28; destroyed by the toggles-off (apply ended 04:45:04Z).

## 3. Costs (estimated; billed amounts at the Phase 16 gate, L11)
- Window 1: estimate about $1.85 typical with tax. Nov 26 posted $1.98 pre-tax.
- Window 2: estimate about $6.4 with tax (cut order applied). Projection about $6.1-6.7 with tax. The EMR B-4core
  idle wait, the 62-minute Neptune load and a 7.3 h break (Neptune stopped) explain most of the overrun.
- L11 basis (a), the human's decision (AWS bill minus the Nov 21-22 accident, with tax): about $19.4-19.95, under
  $20 on the estimate.
- Model spend, tracked separately (prepaid Anthropic): window 2 about $0.65-0.7 (E $0.20, D $0.12, F-api $0.33, smokes
  and demo cents).
- A10 (instructor: "AWS before credits plus all API costs", $25): NOT MET on the strict basis (section 5).
- Details: cost-log.md, including "Phase 15 close: per-window summary".

## 4. Failures, incidents and process deviations (all kept)
- Runner faults:
  - C run 1 (sampler file pre-created; fixed in commit 60cd923, with a regression test);
  - C run 2 (one-attempt reads under transient WSL timeouts; manual purge disclosed);
  - F-api attempt 1 (gate block only in runner.log);
  - F-api job polls (403 on colon paths).
- Infrastructure and process: W1-K1 (EMR rejects min = max scaling); the refused toggles-off-1 deploy; the first
  window-1 load attempt; the cold-start smoke abstention after the Neptune start.
- Incident: INC-2026-11-28-F-API, `docs/incidents/2026-11-28-f-api-task-stop.md`. Root cause partly a defect: the
  shutdown hook has no drain, so an interrupted job gets no terminal write (service-engineer).
- Shell writes against "Files change only through Write or Edit", all disclosed:
  - the orchestrator: a cost-log.md heredoc, and the saved diff output, decisions.md C1;
  - experiment-engineer: one `python3 -` heredoc edit of its own script.
- Harness refusal: the subagent write of `experiments/results/phase-15/summary.md` was refused ("Subagents should
  return findings as text, not write report files"). It was not worked around; the human saves the text.

## 5. Instructor conditions A1 to A11
The reviewed table is in the summary, section 13 (review-report-2.md: APPROVE). In short:

| # | Status |
|---|---|
| A1 | Stated, outside this phase (Phase 14 run 8, ap7-tier-small-8, 56,345 works) |
| A2 | Met for A and B-4core; B-2core EMR only by decision; entity-links shown in neither |
| A3 | Met, with limits (no Spark event log or GC data) |
| A4 | Stated; not an AWS-run measurement (both AWS runs are dblp-only; offline coverage is cited) |
| A5 | Met: 9,500 voyage-4-lite vectors; retrieval quality is Phase 16 |
| A6 | Met in substance. The B manifests' literal configurationHash rule is not met, because the hash covers the cluster ID, the run paths and the run label (cannot match by construction). |
| A7, A8 | Not applicable to the Phase 15 runs; no ER change recorded |
| A9 | Partly met (claude-haiku-5-5 in every audit row; the Bedrock switch not exercised) |
| A10 | **NOT MET on the strict basis** (the human's gate decision, decisions.md G1). The instructor's ceiling is $25 for "AWS before credits plus all API costs". The November AWS bill is about $50.80 with tax (the human's figure). That includes the Nov 21-22 accident, an accidental Neptune db.r8g.xlarge I/O-Optimized deploy outside the project: $27.86 pre-tax, about $32.0 with tax. API costs come on top. Project-only figure, next to it: about $18.8 with tax (the human's $50.80 minus the accident's about $32.0); the orchestrator's earlier projection was about $19.4-19.95 with tax (cost-log.md). Model and Voyage spend come on top of either figure. The project-only figure excludes the accident. That exclusion is the project's own L11 basis, not an exclusion the instructor agreed to. |
| A11 | Partly met, by design (costs before and after credits at Phase 16) |

## 6. Code and configuration changes in this phase
- Commits by the human:
  - 3a15d71 (prep);
  - ce13354, fbe11ac and 69d41a6 (approvedCommit);
  - 403cf38 (W1-K1);
  - ec167a2 (window-2 prep);
  - 60cd923 (C runner fix).
- Uncommitted, for the close commit:
  - `docs/demo-script.md` item 21 (documentation-engineer);
  - `docs/incidents/2026-11-28-f-api-task-stop.md` (incident-responder);
  - `experiments/results/phase-15/` (derived tables, SHA256SUMS, and summary.md once saved);
  - `experiments/scripts/derive_phase15_tables.py` and `experiments/tests/test_derive_phase15_tables.py`;
  - this folder (now excluded through `.git/info/exclude`).
- No production code, Terraform, prompt or constitutional change in the close work (the human: no code changes
  before submission).

## 7. Known limits and carried items, with owners (for Phase 17)
- service-engineer: graceful shutdown. No drain; an interrupted job gets no terminal write; a feature test as
  described (ServiceMain.scala:148-151, HttpLayer.scala:284 and 400-404, QueryService.scala:508-514).
- experiment-engineer:
  - async-probe.sh colon-path signing (:236, :353) and stateless polls counted as pending (:356-358);
  - the gate block reaches only runner.log (api-task-stop.sh:265-277 with scripts/run-experiment.sh:180-187);
  - queue-scaling.sh one-attempt reads and the skipped scale-in wait (:108-124, :156-190, :277-285);
  - N2 test gaps (review-report-2.md).
- infra-engineer: an explicit ECS stopTimeout, if wanted (none set; 30 s default). The API Gateway throttle source
  (rate 10, burst 20), read-only.
- documentation-engineer:
  - the demo-script fixes (the jq `label` keyword; the cleanup.sh listing moved right before the final cleanup; the
    "Gaps and risks" line for item 21; the item-21 incident link);
  - the known limits above in the root README section 9;
  - dead-letter not shown (no consumer reads the queues).
- factory-engineer (false-block list): G1 on the word "shutdown" in a grep pattern; X1 on `$` inside quoted regexes;
  K2 on Python code that names an environment variable; K1 on `.*`.
- One Phase 17 documentation pass with Edit (the human, G1), routed by the orchestrator to each file's owner:
  - review-report-2.md N1, N3 and N4, plus the summary's A10 row updated to the gate decision
    (experiments/results/phase-15/summary.md, experiment-engineer);
  - N2, the two test gaps (experiments/tests/, experiment-engineer);
  - the three README citations in docs/incidents/2026-11-28-f-api-task-stop.md (incident-responder). It has no Edit
    tool, so the edit needs the human, or a factory-engineer change to its tools;
  - the demo-script items above (documentation-engineer).
- Gate items carried from earlier: the os_release_label ignore_changes; rag recommendations for Phase 17; the
  README.md:414 check.sh row; the 4-minute gap in A's Spark state.
- Closed at the gate (G1):
  - the KMS question: threat-model.md:230 says AWS-managed keys, decision T5;
  - the runtime-on DEPLOYED-SMOKE-FAILED: the deploy's own full smoke ran at 17:40Z, before the B-4core load
    finished at 18:50:53Z.

## 8. What is left for the human
1. Save `experiments/results/phase-15/summary.md` from the reviewed text (lines 60-488 of the saved repair output,
   sha256 03a920cf...8747). `SHA256SUMS` stays as it is: it covers `derived/` only, and the summary says so. The human
   verifies it with `sha256sum -c` (G1).
2. Run `scripts/archive-evidence.sh` for both windows, with the labels `p15-w1` and `p15-w2` (and the `-records` and
   `p15-demo` labels).
3. Cleanup is held (G1). `cleanup.sh` deletes the regenerable buckets (graph exports and vectors among them), and
   after that nothing can be reloaded without a new EMR run. The inventories come with the cleanup.
4. Delete the unmasked scratch files (the command is in the morning summary). Remove the worktree
   /tmp/claude-1001/scholarchain-w2fix and its branch p15-w2-c-fix.
5. The gate: human-gate.md (drafted) and commit.txt (after the close commit).

## 9. What is left running
Nothing bills by the hour (post-deploy check 04:45Z: no NAT, EIP, EC2, ECS task, EMR, Neptune, load balancer or
interface endpoint). The stores remain: S3 (8 buckets), S3 Vectors (1 bucket, 5 indexes), DynamoDB (5 tables, on
demand), ECR (3), the secrets, the log groups (14-day retention) and the dashboard.
