# Agent report: documentation-engineer, repair round 1 (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
218,248; 142 tool uses; 375 s.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, repair round 1 after the final review (decision Z10): Part A findings 1 to 18, B-1, B-3 to B-12, P17-H3 (name), the extended README security list.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/README.md
- /home/majorandres/scholarchain/reports/final-report.md
- /home/majorandres/scholarchain/docs/deliverables.md
- /home/majorandres/scholarchain/docs/runbook.md
- /home/majorandres/scholarchain/docs/service-limits.md
- /home/majorandres/scholarchain/docs/api.md
- /home/majorandres/scholarchain/docs/demo-script.md
- /home/majorandres/scholarchain/docs/spark-driver-collects.md
- /home/majorandres/scholarchain/docs/evaluation.md
COMMANDS RUN: read-only greps and sed -n for verification; `ls` of the new link targets; `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS`. All edits were made with Edit only. No sbt, no AWS call.
TEST RESULTS: none run. `sha256sum -c --quiet SHA256SUMS` in experiments/results/phase-16, run after the docs/evaluation.md edit and again at the end: rc=0.
VALIDATION RESULTS: each finding was checked against its cited source before the text changed (K28, variables.tf 119-168, 25-check.log line numbers, main.tf 289/314/321, plan.sh usage, archive-evidence.sh, cleanup.sh and infra README, PathsJob and ExportSpec, cases.jsonl counts, Phase 14 cost log, manifests). Link check: see below (the full script was blocked by the guard).
ASSUMPTIONS:
- Phase 16 clean-check total is quoted as 2,775 (docs/evaluation.md section 8). The Phase 15 gate's own wording "534, 201 and 375" is left where it quotes the gate.
- Line numbers for 25-check.log are identical in 25-check.log and 25-check.plain.txt (checked).
- The first approvedCommit pin was a35a919 (d1-d3-planning report line 30). I wrote that Phase 15 re-pinned more than once, because history shows 3a15d71 and 403cf38 pins between a35a919 and ec167a28 (set in 69d41a6).
- The loader and embedding worker are described as run on demand as one-off ECS tasks, per variables.tf comments, the deployment report ("api and three loader tasks") and the reviewer's citation of the phase-14 final report. I did not re-read phase-14 final-report section 2.
RISKS: (1) The full link-check script was blocked by the guard (X1 on an inline python3 -I -c), so there is no repository-wide link-check total from this run; I did not retry or write a helper. (2) The service-count wording leaves the baseline judgment to the human, as instructed. (3) The runbook resource-class table states the default cleanup deletes everything in state except module.data_lake_evidence (per cleanup.sh header and infra README); it was not replayed and the human's rehearsal log decides the exact list. (4) The cleanup logs under docs/agent-runs/phase-17/logs/ (cleanup-rehearsal.log, cleanup-final.log) now exist; I did not read or use them, per the order.
MANUAL ACTION REQUIRED: the human types the university email (Z3), the video link, repository URL, final tag and Phase 17 commit (markers left). The orchestrator should rerun a link check, because mine was blocked.
BLOCKED-ON OWNER: none for the documentation items. B-2 stays with incident-responder.
BLOCKED-ON EVIDENCE: none
NEXT GATE: the fill run (clean-checkout counts, cleanup, billed totals, factory counts, release manifest), then code-reviewer review-report-2.md.

FINDING TABLE (file:line are current lines after my edits)
| Finding | Fixed where |
|---|---|
| A1 deadline | README.md:26 (deviations row, K28 cited, human's relay, Teams, no screenshot), README.md:846 (section 12; marker removed), final-report.md:70 (section 1), P17-H5 stated. |
| A2 service count | final-report.md:447 (section 13 rewrite: two services, two one-off task definitions, three ECR repos, `--groups` split not deployed, judgment is the human's), :790, :37; README.md:820 (D06-D11 row), docs/deliverables.md:195 (D11). "One deployed service, not three" removed. |
| A3 and B-1 30 s | final-report.md:465 (verdict refuted for the deployed configuration, 60000 default remains a known limit, above 30 s not exercised, link to the real anchor). |
| A4 and B-6 doubled run | README.md:143 and :776 (L3 row), final-report.md:526, docs/runbook.md:114 (three runs: test 1453-3133, contractTests 3135-3162, second full pass 5158-6050 via markTestRun, build.sbt 366-374). |
| A5 20.50 USD | README.md:584 (cites L15b log line 13; 14.25 flagged stale). |
| A6 7fb89aa | README.md:15, docs/deliverables.md:8-10 (code commit and follow-up commit; accepted commit 97093696f62f...). |
| A7 tier-tiny | final-report.md:115 (sampled tier, dblp-subset-v3, D1, 2026-11-26; citations to manifest:86, coverage:75, datasets README:26). |
| A8 fake key strings | final-report.md:548-560 (strings removed; described by file:line and counts; points to README). A grep for the sk-ant, AKIA and ASIA prefixes now finds nothing in README, final report or docs/*.md. |
| A9 G1 deviation | final-report.md:870 (G1 text, reason INPUTS.sha256:741, P17-H4), README.md:714, deliverables.md:260-ish (D14 summary row). |
| A10 675 vs 696 | final-report.md:141 area (675 cases, 21 comment or blank lines). |
| A11 six files | README.md:743 ("Six test files"). |
| A12 jar sum | README.md:777 (`9b1629b30a0e...8381e156f`). |
| A13 toggles-off | README.md:23 (Neptune 9, network 3, runtime_compute 19; no EMR cluster active). |
| A14 cost-log date | final-report.md:704 and the FILL marker text at :731 ("reported by the human 2026-11-23"). |
| A15 clean-check total | README.md:143 and L3 row, deliverables.md:88 (2,775). |
| A16 legend and tense | final-report.md:29-35 (legend), :671 (future tense for the RISKS fix). |
| A17 docker cp | README.md:173 (exact form from Dockerfile line 10, labelled not replayed as a separate step), docs/runbook.md:97. |
| A18 citations | final-report.md:40-42 (22 items: the human's statement, cited), :847 (SQS 4 queues), deliverables.md (SQS in kept list; "Phases 09, 10, 11 and 13 to 16; Phase 12 has none"; 22 items cited). |
| B-3 line numbers | docs/service-limits.md:150, :152-154, :252 (289, 314, 321); docs/api.md:71 (314). Verified at 7fb89aa. |
| B-4 cleanup classes | docs/runbook.md:420-460 (every class table, complete default listing, instructor-approval condition from infra README:706, base-stack list incl. SQS, Step Functions, IAM, budget, CloudTrail, alarms, network). |
| B-5 archive command | docs/runbook.md:508-512 (`--records-dir` and `--plans-dir` at an empty folder). |
| B-7 approvedCommit | docs/runbook.md:69 (a35a919, intermediate re-pins, ec167a28 set in 69d41a6). |
| B-8 plan.sh and duplicate | docs/runbook.md:133 (usage line), duplicate "Needs ... Order:" removed in section 9. |
| B-9 spark-driver-collects | row ExportIo:161 now ExportSpec.scala:181; benchmark.pairsFile roots (executor-side) added; new limit 6 (default autoBroadcastJoinThreshold, Fixture.scala:453); README.md:733 and deliverables.md:146 say six limits. |
| B-10 range | docs/service-limits.md:200 (p50 7.97 s to max 27.05 s, with CSV lines). |
| B-11 demo rule 7 | docs/demo-script.md:56-58. |
| B-12 evaluation 10.8 | docs/evaluation.md:1209 (matches 8.3 wording). |
| Name P17-H3 | README.md:3, final-report.md:3, deliverables.md:18 and :413; email marker kept; no email address anywhere. |
| README security | README.md:743 and :753-757 (Q15Support.scala:80 with patch :2582, ReadinessSpec.scala:11 with patch :2106, smoke-test.sh:168; no strings or prefixes reproduced) and :759 (history scan covered only the Anthropic-style and AWS forms; Part B check 8 covered more; git-ignored paths not scanned). |
Not fixed: none of the listed documentation-engineer findings. B-2 (incident record) is not mine.

MARKERS LEFT
- HUMAN B4: README.md lines 3 (email), 22, 27, 28, 91, 241, 580, 815, 828, 835, 836, 841 (video link, repository URL, final tag, Phase 17 commit); final-report.md 3, 9, 33 (legend text), 890; deliverables.md 18 (legend), 35, 36, 37, 77, 324, 403; demo-script.md 3 occurrences. The deadline marker was removed.
- P17 FILL (not touched): README.md 8, final-report.md 10, deliverables.md 11, runbook.md 3, evaluation.md 4, demo-script.md 5 (clean-checkout counts, cleanup, inventories, billed totals, factory counts, release manifest).

Replayed commands
- `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS`: rc=0 (after the docs/evaluation.md edit).
- Read-only verification greps and `ls` of link targets: observed as described above.

Not replayed
- AWS commands, cleanup, `archive-evidence.sh`, the `docker create`/`docker cp` form (labelled "not replayed as a separate step"), and any sbt run. Evidence sources are named in the text.

Link check
- A full repository-wide link check was attempted with an inline `python3 -I -c` scan and was blocked by guard class X1 ("command substitution in command position"). I did not retry in another form or write a helper script. Totals: none from this run.
- Substituted check: `ls` confirmed every new link target exists (phase-14 decisions, final-report, human-gate and cost-log; phase-15 human-approvals, human-gate, final-report and the d1-d3 planning report; phase-16 commit.txt; phase-17 orchestrator-notes and L15b log; runtime_compute main.tf and variables.tf; datasets files; the deployment report; docs files). The new anchors `service-limits.md#api-gateway-30-second-integration-timeout-verdict` and `README.md#10-security` match their headings (service-limits.md:157, README.md:737). The last full run (B1-fill) was 1,257 links, 0 broken, 67 expected later; please rerun it, since I added links and the cleanup logs now exist.
```

---
Orchestrator notes (2026-11-29): the repository-wide link check is redone in the fill run (the B1-fill checker
script in the session scratchpad, run as a file with `python3 -I`, as B1-fill ran it). The cleanup logs arrived at
13:25 and 13:29 CST; the orchestrator scanned both before any agent used them (see `orchestrator-notes.md`).
