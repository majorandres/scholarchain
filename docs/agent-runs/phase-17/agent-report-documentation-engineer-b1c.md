# Agent report: documentation-engineer, wave B1-c (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
345,787; 222 tool uses; 720 s.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, wave B1-c. Eight files: docs/architecture.md, data-lineage.md, threat-model.md, service-limits.md, api.md, runbook.md, demo-script.md, evaluation.md. Tasks 1 to 9.
FILES CREATED: none
FILES MODIFIED:
- docs/architecture.md
- docs/data-lineage.md
- docs/threat-model.md
- docs/service-limits.md
- docs/api.md
- docs/runbook.md
- docs/demo-script.md
- docs/evaluation.md
(OUTPUTS, not repo files: a link-check script at /tmp/claude-1001/-home-majorandres-scholarchain/de91c9c8-b5e1-4d15-9339-f044f946675c/scratchpad/linkcheck.py)
COMMANDS RUN: read-only grep, sed -n, ls, wc, find; `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS`; `python3 -I` of the scratchpad link-check script; `git status --short`. No sbt, no AWS call, no replay of any documented command. No guard block occurred.
TEST RESULTS: none run. `sha256sum -c --quiet SHA256SUMS` in experiments/results/phase-16 exited 0 (no output).
VALIDATION RESULTS:
- Link check of the 8 files: 692 relative links, 0 bad, 29 anchors checked and all match, 6 "expected later" (reports/releases/release-manifest.json x2, docs/agent-runs/phase-17/logs/cleanup-rehearsal.log x2, clean-checkout-check.log x2). docs/spark-driver-collects.md already exists and the `#known-limits` anchor resolves.
- No 12-digit account number, email address, key or personal home path in the 8 files (grep). No live API URL written.
- No `(Part B)` placeholder is left in the 8 files. Remaining "Part A draft" and `b29c6ef` mentions are deliberate history notes.

30-SECOND GATEWAY CONFLICT, VERDICT: REFUTED for the deployed configuration. The gateway behaviour above 30 s is "not exercised". The Part A claim was wrong because it missed an override.
- Terraform sets SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS=25000 on the api task (decision K6, commit 459e821, docs/agent-runs/phase-14/decisions.md:47; infra/terraform/modules/runtime_compute/variables.tf:295-298; main.tf:38). Task definition api:6 carried it (phase-15 agent-report-experiment-engineer-exp-d-collection.md:99).
- Phase 14 smoke 2026-11-25T22:51:39Z: check 3 status=200 VERIFIED, 6 of 6 (docs/agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json). The record has no latency.
- Experiment D (phase-15 summary section 6, derived/d-per-level.csv): 200 latency max 22.97 s (c1) and 19.98 s (c10). One 202 RUNNING after 27.34 s (c10). Gateway 5xx: 0.
- Experiment E (summary section 7, derived/e-per-mode-group.csv): 200 max 27.05 s. One fused 202 RUNNING after 27.11 s ("the 25 s sync wait"), and the job later SUCCEEDED.
- F-api (summary section 8): all job polls returned 403, so they carry no latency. Not every raw request file was re-read, so "none over 30 s" means none in the cited records.
- The 60000 default in scholarchain-defaults.conf still exceeds the limit and is safe only because of the Terraform override. This is a known limit. The status and body API Gateway returns when an integration exceeds 30 s was never observed.
- Updated: docs/service-limits.md (section renamed "API Gateway 30-second integration timeout: verdict", anchor `#api-gateway-30-second-integration-timeout-verdict`, plus the summary, the config row and "Not verified"), docs/api.md (sections 4, 10 and 12), docs/threat-model.md, docs/runbook.md, docs/demo-script.md, docs/architecture.md.

TABLE: review findings to where fixed (file:line at the end of this run)
| Finding | Fixed where |
|---|---|
| A-1 | architecture.md:200 (edge `OBS -.->|CloudTrail trail| LOG`; `OBS -.-> REP` removed) |
| A-2 | runbook.md:296 (breaker row marked H, not known to hold execute-api:Invoke), runbook.md:357 (section 8 step 3), and the evidence-404 row beside :296; api.md section 3 (the same statement) |
| A-3 | runbook.md:304 (ER prefix row: no deletion; a new --run-label never reaches the old prefix; a same-segment manual rerun is a separate human destructive decision) |
| A-4 | runbook.md:42 (cleanup.sh exits 1 on bad usage and has no exit 3; its out-dir defaults to /tmp/scholarchain-cleanup; archive-evidence exits 3), runbook.md section 9 step 4 (how the inventories reach the repository via `--include`, or a manual copy) |
| A-5 | runbook.md:155 (admin profile must be exported for the terraform output calls; RAW definition added to AP7 step 3; N8 root cause is infra-engineer's) |
| A-6 | api.md:237 (retries), threat-model.md:323 |
| A-7 | api.md:162 (questionChars, truncation added to the explain field list) |
| A-8 | architecture.md section 3, Hadoop paragraph (.xml.gz is one split; only .xml.bz2 is splittable) |
| A-9 | architecture.md:43 (the ownership summary with its exclusions) |
| A-10 | service-limits.md section "verdict" (cites phase-09/human-gate.md:31, labelled local) |
| A-11 | runbook.md:66 (the put-secret-value argv exposure stated as a known limit; infra README line 854) |
| N-2 | evaluation.md:748 (method sentence), the 19-line table counts after it (w2e1 three; exp-c, d1-d2-prep, l13, b2, w2e3 two; service-engineer three; the rest one) |
| N-3 | evaluation.md:1051-1052 (Source column now links group 5 summary.json) |
| N-4 | evaluation.md, 7.2 H-19 table, phase 05 row (review-report.md:16 REQUEST_CHANGES, repair-01:27 APPROVE) |
| N-5 | evaluation.md:490 (HYPOTHESIS, unverified) |
| N-6 | evaluation.md cost-log table intro (label aws, estimated) and :813 (label local) |
| N-7 | evaluation.md:933 (new measured paragraph in 8.2) |
| N-8 | evaluation.md 1.5 list (B-4core +$0.3 overrun added) |
| N-9 | evaluation.md:443 area, 5.2 table row (48 linked bundles only) |
| NOTE | evaluation.md 8.3 (two labelled-unverified explanations) and 10.8 |
| 10.11 | evaluation.md:77-79 and the 10.11 intro: "known limits, not fixed in Phase 17" (no script change, no -v2 folder, no experiment-engineer wave) |
(N-1 was fixed at the Phase 16 gate and is already in evaluation.md 1.5.)

MARKERS
- [P17 FILL]: architecture.md:8 (cleanup inventories D20); threat-model.md:6 (clean-checkout counts), :427 (rehearsal), :428 (inventories); runbook.md:12 (B2 replay), :416 (rehearsal), :440 (inventories and cleanup result), :466 and :468 (open-items list); evaluation.md:667, :1052, :1085, :1132 (billed total after the final cleanup, H-22, each of 6.2, 9.1, 9.3, 10); demo-script.md:18 (B2 replay), :90 (item 22), :149 and :276 (clean-checkout result), :386-387 (rehearsal and inventories).
- [HUMAN B4]: demo-script.md:9, :64, :412 (demonstration video link).

PART B PLACEHOLDERS: every `(Part B)` in the seven Part A documents was replaced by a fact from the Phase 14 to 16 records (label aws, with the file cited) or by "not recorded" with the reason. The status lines now say Part B, code commit 7fb89aa. Phase 14 to 15 facts used: plan checksums (p14-base and p14-toggles-off-17), image tag bc78a8f4c024 and its digest, run 8 and its run ID, Neptune load counts, vector counts, the F-api incident.

DIFFERENCES FOUND (repository wins)
1. Part A said eleven EMR steps. There are twelve (an `exports` step was added in Phase 14, K27). Fixed in architecture.md, service-limits.md and runbook.md.
2. EMR instances are m5.xlarge (K9: EMR rejects m5.large), not m5.large.
3. Neptune: db.r6g.large was used for every load (K31). The default is db.t4g.medium.
4. The Phase 15 EMR comparison used fixed 2-core and 4-core clusters with no managed-scaling policy (W1-K1).
5. The EC2 vCPU quota L-1216C47A was 16, then raised to 24 on 2026-11-26. This is now in service-limits.md.
6. The data-lineage `EmbedMain run` text lacked the required `--max-units`. Fixed.

RISKS: (1) The live recording is not in the repository. Live IDs and response bodies were not archived as files, so data-lineage.md and api.md say "not recorded" rather than reproduce them. (2) The demo "recorded: yes" statuses come from the human's statement and phase-15 decisions.md, not from files I could open. Item 22's `cleanup.sh --list-only` listing is still to come; only a `terraform state list` was recorded. (3) The "no response over 30 s" claim covers only the cited records, not every raw request file. (4) The README/deliverables request in the late coordinator message (a Spark known-limits entry in README section 9 and a deliverables D08 link) was not done: those are the B1-a files. What I did: architecture.md now links spark-driver-collects.md and its `#known-limits` anchor. B1-a still has to add the README section 9 entry and the deliverables index link. The five Spark limits are listed in docs/spark-driver-collects.md under "Known limits". (5) Defects found and not fixed, as known limits: the 60000 default of syncTimeoutMs; the api shutdown has no drain (INC-2026-11-28-F-API); the stale "unverified (G7)" comment; the services README drift; no authorization grant for scholarchain-ro on execute-api (A-2); the secret-value argv form (A-11); the AP7 sequence's missing admin-profile export (A-5). (6) rollback.sh never ran on AWS (no rollback-record in the Phase 14 or 15 evidence). The runbook says so. (7) The README ("Not replayed") and all AWS commands stay not replayed. No account ID, email or key was written.
MANUAL ACTION REQUIRED: the human fills the [P17 FILL] and [HUMAN B4] markers. The human runs the cleanup rehearsal, the final cleanup and the inventory copy on 2026-11-30 as in runbook.md section 9.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: B2 replay results and the link-check log; B1-fill; B3 clean-checkout run and the final review.

Replayed commands:
- `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS`: exit 0, no output.
- scratchpad link check (python3 -I): 692 links, 0 bad, 6 expected later, 29 anchors OK.
Not replayed: every documented command in the 8 files. Local ones (sbt check, check.sh, smoke-test --local, hook tests) are left to B2. All AWS commands (plan, deploy, pipeline, loader, smoke --aws, rollback, cleanup, archive-evidence with AWS options) are documented from their script headers and the Phase 14 and 15 records. I read cleanup.sh and archive-evidence.sh in full.
Link check: see VALIDATION RESULTS.
```

---
Orchestrator check (2026-11-29):
- `infra/terraform/modules/runtime_compute/main.tf:38` sets `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS` from
  `var.api_query_sync_timeout_ms`, whose default is 25000 (`variables.tf:294-300`). The REFUTED verdict for the
  deployed configuration holds; the Part A orchestrator note (item 3) missed this override.
- `sha256sum -c --quiet SHA256SUMS` in `experiments/results/phase-16` rerun by the orchestrator: rc=0.
- RISKS (4): the orchestrator's message with the Spark known limits was sent to this run by mistake (it was meant for
  B1-a). It was re-sent to B1-a with the 30 s verdict's new anchor. The agent correctly left B1-a's files alone.
- RISKS (2): item 22's `cleanup.sh --list-only` listing comes from the human's Monday run (or the Sunday rehearsal).
