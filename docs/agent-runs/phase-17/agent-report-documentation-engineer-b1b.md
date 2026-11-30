# Agent report: documentation-engineer, wave B1-b (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
337,832; 78 tool uses; 629 s.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, wave B1-b: create reports/final-report.md (spec D18, autograder W01), 25 sections in the spec order, plus the errata and release-manifest paragraphs.
FILES CREATED: reports/final-report.md (full path /home/majorandres/scholarchain/reports/final-report.md, 846 lines). The reports/ folder already existed (reports/deployments/).
FILES MODIFIED: none
COMMANDS RUN: Read and read-only grep, sed, ls, wc, sha256sum and git rev-parse (inspection only); Write and Edit on my file only; one link-check script (python3 -I, script kept in the session scratchpad, not in the repository). No sbt, no AWS, Anthropic or Voyage call. I did not read, print or log ANTHROPIC_API_KEY or VOYAGE_API_KEY.
TEST RESULTS: not run (reports/** is not a checked path, and the order forbids running sbt).
VALIDATION RESULTS: Link check (details below): 178 links, 177 resolve, 0 broken, 1 expected later, 37 anchors all match. The file has no account ID, email address, key, or personal home path (grep for "/home/", "@" and 12-digit numbers matched only "recall@1, @3" text). Observed: sha256 of experiments/results/phase-15/summary.md equals the value pinned at experiments/results/phase-16/INPUTS.sha256:741 (fff6718a...26266).
ASSUMPTIONS: (1) The student name is a marker; I did not write it, although the human's name appears in older gate files. (2) The "Gate-recorded repair rounds" total of 29 is my own sum of the evaluation 7.2 table, labelled "computed here". (3) The summary line numbers in the errata are the frozen file's lines; the Phase 15 review's "S L" numbers are 59 higher (verified by text match at lines 313, 395, 413, 428, 12). (4) "Eight S3 buckets" is quoted from the Phase 15 final report; my reading that they are the seven purpose buckets plus the state bucket is an inference and is not asserted in the file. (5) The Phase 14 cost log calls the $27.86 charge "an unrelated personal project" and the Phase 15 gate calls it "an accidental deploy outside the project"; the report states both descriptions and the shared amount.
RISKS: (a) Discrepancies I found in files I do not own, for the orchestrator to route. docs/architecture.md (lines 125 and 198) and docs/runbook.md (line 170) say eleven EMR steps, while infra/terraform/README.md (lines 406 and 602), evaluation 6.2 and decision K26 say twelve (the exports step). docs/architecture.md section 3 gives Neptune db.t4g.medium as the choice, while the loads needed db.r6g.large (decision K31; Phase 14 gate). (b) The AWS runs A and B used the dblp-only profile, so OpenAlex, Crossref and ORCID were not part of any AWS measurement; the report states this in sections 3 and 22. The spec's minimum criterion 2 ("at least three additional real datasets are linked") is met only by the local tier-main run, so the instructor may read it as a gap. (c) The deployment is one api ECS service with three route groups, not three deployed services; stated in sections 13 and 23. (d) The Phase 1 scratch scripts (E03) are not recoverable, so the pass counts in those reports are archived claims; stated in section 4. (e) Seventy-five factory counts are not derived and the Phase 16 and 17 factory counts are a [P17 FILL]; stated in section 19. (f) The summary.md errata (N1, N3, N4, A10 row) cannot be fixed in place because of the hash pin; N2 is a known limit. (g) A10 is NOT MET on the strict basis; both gate figures are quoted verbatim in section 20. (h) The key-scan statement in section 16 covers only sk-ant- and AKIA/ASIA formats, as the orchestrator notes say. (i) Guard blocks hit: X1 (read-only grep with a "|sh|" regex alternation) and X1 (read-only awk with $1 in a pipeline), both read-only inspection commands; neither was worked around. I reran each as simple separate commands (fixed-string grep; no awk). The Grep tool was not available to me.
MANUAL ACTION REQUIRED: The human fills the [HUMAN B4] markers (name and email, video link, final tag name). The orchestrator or documentation-engineer fills the [P17 FILL] markers after B2, B3 and the Monday cleanup. The human confirms the Phase 17 manual steps at the gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: B1-fill (replay results, clean-checkout counts, link-check log), then B3-r review (review-report.md), then the Monday B1-final fill-in (billed totals, inventories, manifest gaps).

Replayed commands
- sha256sum experiments/results/phase-15/summary.md: fff6718aad0af0fe0b1e398b23376c6c950fae32520db6d073dee1931ee26266, equal to INPUTS.sha256:741.
- git rev-parse --short HEAD: 7fb89aa.
- wc -l .claude/hooks/tests/cases.jsonl: 696 (cited in section 4).
- The link-check script (below).

Not replayed
- sbt clean check, sbt check, packaging, terraform fmt and validate, script --help: not run (the order forbids it). The report marks them [P17 FILL] for wave B2.
- All AWS commands (plan, deploy, pipeline, experiments, cleanup, archive-evidence): documented from archived records (the Phase 14 deployment report, human-approvals, the Phase 15 final report and cost logs).
- The Phase 16 regeneration (86 of 86 equal) and the clean checkout of commit 062bc7b (2,775 tests): quoted from docs/evaluation.md section 8 and the Phase 16 validation log, not replayed by me.

Link check
- Method: every Markdown link target in reports/final-report.md, resolved relative to reports/, code fences excluded. Anchors checked against GitHub-style heading slugs of the target .md file.
- Result: 178 links, 177 resolve, 0 broken, 1 expected later (../docs/deliverables.md, B1-a), 0 external, 37 anchors found and matching, 0 anchor mismatches. docs/spark-driver-collects.md already exists in the working tree, so it resolved.
- reports/releases/release-manifest.json and docs/agent-runs/phase-17/logs/ are named in plain text (backticks), not as links, so they are not counted. Save the result as logs/link-check.log in B2 if wanted.

Markers (file reports/final-report.md)
[HUMAN B4]
- line 3: student name and university email (Z3)
- line 9: demonstration video link
- line 843: final tag name
[P17 FILL]
- line 496: clean-checkout sbt clean check result and test counts at 7fb89aa
- line 500: local command replay results (B2)
- line 603: factory counts for Phases 16 and 17
- line 636: confirm which Phase 17 manual steps were done
- line 691: billed totals after the final cleanup
- line 692: costs before and after credits (A11)
- line 693: Anthropic and Voyage provider-console totals
- line 798: B2 replay results and log paths
- line 809: terraform validate result
- line 819: cleanup rehearsal output
- line 820: inventories before and after cleanup
- line 844: release-manifest fields without a record
(Lines 29 and 31 describe the marker formats and are not fill-in points.)

Checklist: the 25 sections and their heading lines
1 Problem and motivation: line 44
2 The three collaboration research questions and required metrics: line 68
3 Dataset selection and licenses: line 90
4 Agentic software factory architecture: line 118 (E03 scratchpad-scripts table and the committed .claude/hooks/tests/ statement are here)
5 Authority and ownership design: line 184
6 Human gates and repair loops: line 214
7 Hadoop pipeline: line 264
8 Entity-resolution method and evaluation: line 288
9 Spark coauthorship graph, collaboration metrics, paths, communities, bridge analysis, and temporal analytics: line 322
10 Storage architecture: line 355
11 S3 Vectors and optional OpenSearch design: line 378
12 Runtime collaboration-analysis agents: line 401
13 Microservice architecture and API: line 429
14 Terraform architecture: line 452
15 Build, deployment, experiment, and reproduction automation: line 479
16 Security and threat model: line 504
17 Elasticity experiments: line 531
18 Retrieval and answer evaluation: line 570
19 Agentic factory evaluation: line 587 (the four Z7 categories, the "not derived" counts, and every disclosed manual edit are here)
20 Cost analysis: line 644
21 Failures and incident analysis: line 695
22 Threats to validity: line 730
23 Limitations: line 745
24 Lessons learned: line 774
25 Reproduction and cleanup instructions: line 794
Extra sections after 25: Errata (line 824: N1, N3, N4, the A10 row, and N2 as a known limit) and Release manifest paragraph (line 840).

Optional parts stated as not implemented: OpenSearch (sections 11, 23), GitHub Actions (sections 15, 23; .github does not exist), the Bedrock switch not exercised (sections 12, 23), the embedding-queue consumer and dead-letter behaviour (sections 17, 23), the SQS query queue, Glue, EventBridge and interface endpoints (section 23), automatic EMR elasticity (sections 17, 23). Also stated: D at c100, worker F and E 4-repeat not run by decision.
```

---
Orchestrator check (2026-11-29):
- 846 lines; the 25 numbered headings plus "Reading guide", "Errata" and "Release manifest (Z9)" are at the lines
  reported. No 12-digit number and no `/home/` path in the file. `audit_g3.py` is named in
  `docs/agent-runs/phase-01/agent-report-group-3.md`, `agent-report-repair-01.md` and `agent-report-repair-02.md`.
- RISKS (a): already fixed by B1-c in the working tree (architecture.md and runbook.md now say twelve EMR steps;
  architecture.md:146 and :334-335 and runbook.md:151 give db.r6g.large for the loads, K31).
- RISKS (b) and (c) are baseline-criterion disclosures for the human. For the B3 reviewer: section 13 says "one
  deployed service, not three"; the Phase 14 gate records two ECS services (`api:4`, `worker-service:4`) and three
  ECR repositories. The reviewer checks that wording against the deploy record.
