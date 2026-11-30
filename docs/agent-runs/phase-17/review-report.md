# Review report, Phase 17 Part B (wave B3-r, code-reviewer, two parts split by scope)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed, and, disclosed
here, the key prefixes of the fake test values quoted in Part A finding 8 and Part B check 8 (and the AWS
documentation's example secret) are replaced by bracketed descriptions, so that a key scanner (autograder K01/K02)
does not match this file. No other text was changed. Part A covers
README.md, docs/deliverables.md and reports/final-report.md. Part B covers the other documents, the incident diff,
the 22 demonstration items, the runbook cleanup and the repository-wide identity and secrets check. Combined
verdict at the end.

## Part A (subagent tokens 401,987; 201 tool uses; 773 s)

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 17 Part B, wave B3-r, final review, Part A of two (decision Z10). Read-only review of README.md, docs/deliverables.md and reports/final-report.md (uncommitted working-tree changes on HEAD 7fb89aa), checked against the code, the records and the course specification.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob were all available and worked.
TEST RESULTS: reported, not observed. The work order reports no test result. The clean-checkout `sbt clean check` counts are still a `[P17 FILL]` marker. I read the B2 replay logs that were copied into docs/agent-runs/phase-17/logs/replay/ and quote them below as recorded evidence. I did not run anything.
VALIDATION RESULTS: 2 MAJOR, 6 MINOR and 10 NIT findings, all verified against the files. No CRITICAL finding. More than 40 numbers, IDs and citations were traced (list at the end); apart from the findings below they match their sources.
ASSUMPTIONS: The `[P17 FILL]` and `[HUMAN B4]` markers are expected and are not findings on their own. The replay logs under docs/agent-runs/phase-17/logs/ are taken to be the human's verified copies (orchestrator-notes difference 3). Line numbers refer to the working-tree files as read on 2026-11-29.
RISKS: Without a repair, finding 1 tells a grader that the repository holds no record of the deadline change, but one exists. Finding 2 gives a grader a wrong count of deployed services for a baseline item. Finding 9 adds fake key-prefixed strings to a new file that a key scanner may flag again (autograder K01/K02).
MANUAL ACTION REQUIRED: The human decides two things. (a) Whether K28 (the human's relay of the instructor's extension) is enough evidence for the deadline, or whether to add the instructor's own message. (b) How the errata approach (finding 11) relates to the Phase 15 gate disposition G1, since orchestrator-notes Part B item 1 records that approach as "pending the human's answer".
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: One repair round by documentation-engineer on the findings below, then code-reviewer re-review (review-report-2.md) together with the Monday fill-in.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input or evidence | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | README.md:840 (also :26 and the marker text) | The README says: "No instructor record of that change is in the repository: [HUMAN B4: evidence of the deadline change, if it is an instructor-approved deviation]". But docs/agent-runs/phase-14/decisions.md:618-622 records "K28: deadline extended (2026-11-24, the human)", quoting the human: "the instructor extended the deadline to Mon Nov 30, 8:00 PM CST". The same fact is in phase-14/final-report.md:66 and reports/deployments/2026-11-23-course.md:78. The "Instructor-approved deviations" row (:26) leaves this deviation out. | The spec grades only commits made before 2026-11-25 23:00 CST "unless the instructor states otherwise". The README tells the grader there is no record of the extension when K28 exists, and the marker misdescribes what the human has to add. Fix: cite K28, say that it is the human's relay rather than the instructor's own text, and let the marker ask only for the instructor's message if the human wants to add it. | documentation-engineer (decision on extra evidence: the human) | Grep "K28\|deadline" in docs/agent-runs/phase-14 and reports/deployments; Read decisions.md:616-625. |
| 2 | MAJOR | reports/final-report.md:436-438 and :764 | The report says "This is one deployed service, not three." and "(one service ran, with three route groups)". The records show more. Terraform defines four task definitions (`api`, `worker`, `worker-service`, `loader`), and two of them are ECS services (`api` and `worker-service`, is_service=true): infra/terraform/modules/runtime_compute/variables.tf:118-171 and main.tf:63, :79-205. The deployment report shows both services running revisions 1 to 4 (reports/deployments/2026-11-23-course.md:22, :24-26, :198, :503, :509). The human's own plan check reads "runtime_compute[0] 19 (api + worker services, …)" (phase-15/human-approvals.md:27). The loader and the embedding worker ran as one-off tasks (phase-14/final-report.md section 2). The report also contradicts itself: :34 ("the API, the worker service") and :819 ("the API and worker services"). | This is a false count on a graded baseline item ("At least three independently deployable runtime services exist"). An accurate statement: two ECS services ran (`api`, serving all three route groups, and `worker-service`, a queue-scaled holding service that runs no application code), plus two task definitions run as one-off tasks (loader, embedding worker), from three ECR repositories. Whether that meets the baseline is the human's judgment and should be stated as such. | documentation-engineer | Read variables.tf:89-171 and main.tf:63-205; Grep "worker-service" in the deployment report and the phase-15 approvals. |
| 3 | MINOR | reports/final-report.md:444-447 | The report says "Two limits come from measurement. The gateway has a 30 s integration timeout, which conflicts with the service's synchronous query timeout ([service-limits.md], "Known conflict")". docs/service-limits.md:157-191 now gives the verdict "refuted for the deployed configuration": Terraform sets the timeout to 25000 ms (K6), no request over 30 s went through the gateway, and the conflict was never measured. README:725 agrees. "Known conflict" was the Part A section name (agent-report-documentation-engineer-a1.md:44) and no longer exists in service-limits.md. | The report describes a defect in the deployed system that its own documents refute, and cites a section that does not exist. | documentation-engineer | Read service-limits.md:38-44 and :157-191; Grep "Known conflict" (0 hits in service-limits.md). |
| 4 | MINOR | README.md:143, :769; reports/final-report.md:503-504 | These lines say: "The log holds two test blocks, because the check alias runs `test` and then `contractTests` … B2 did not investigate why contractTests repeats the full counts". In 25-check.log, lines 3135-3163 are the contractTests block: nine "No tests to run for … testOnly" Total 0 lines plus the Total 50 line from the three *ContractSuite suites. The second full block (3164-6052) starts with the scalafmt checks and ends with "Test marker updated after 9 passing test tasks". That is `markTestRun`, which reruns `(Test / test).all` (build.sbt:366-374), as README:141 itself says. The error comes from agent-report-documentation-engineer-b2.md:64. | The cause of the doubled test run (a carried observation for build-engineer, README:720) is misattributed. | documentation-engineer (the doubled run itself: build-engineer) | Read 25-check.log:3128-3172 and build.sbt:352-394. |
| 5 | MINOR | README.md:584 | The README says "The hard ceilings sum to 14.25 USD against the 25 USD course ceiling (phase-13 …r1.md)". The replay validator prints "sum of hard ceilings: 20.50 USD" (L15b-validate-manifests.log:13; 25-check.log:242), and README:777 reports 20.50. | A stale Phase 13 figure is presented as the current state of the manifests, and the README contradicts its own replay row. | documentation-engineer | Grep in both logs. |
| 6 | MINOR | README.md:15; docs/deliverables.md:8-9 | Both files call `7fb89aa` "the Phase 16 accepted commit". But phase-16/commit.txt is `97093696f62f…`, and 7fb89aa is the follow-up commit "phase-16 human: record accepted commit hash". README:90 and final-report.md:5-6 have it right. | A grader comparing against commit.txt finds a mismatch. 7fb89aa is the code commit, not the accepted commit. | documentation-engineer | Read phase-16/commit.txt; git log in the session context. |
| 7 | MINOR | reports/final-report.md:107-108 | The report says "The data was cut into nested tiers by year before any Hadoop job ran ([Phase 4 gate]): tier-tiny 10,000 works, …". But tier-tiny is a sampled tier (the 10,000 tier-small works with the lowest sha256 of the record key), cut on 2026-11-26 under rule dblp-subset-v3 (decision D1, Phase 15): dataset-manifest.yaml:86, enrichment-coverage.md:75, datasets/README.md:26. The Phase 4 gate (:31) lists three tiers only. | A dataset provenance claim is wrong for tier-tiny, and the cited source does not support it. | documentation-engineer | Grep "tier-tiny" in datasets/ and in phase-04/human-gate.md. |
| 8 | MINOR | reports/final-report.md:530-531 | This section reproduces `[Anthropic key prefix]SENTINEL`, `[Anthropic key prefix]THIS`, `[Anthropic key prefix]SECRET` and `[AWS key prefix]TEST`. They are the only key-prefixed strings in the three files (Grep). README:743 avoids them on purpose "so that a scanner does not match this README". | The values are fake, so nothing is exposed. But they reintroduce a possible K01/K02 scanner match in a new file, against the README's own policy. Describe the forms as README:753 does. | documentation-engineer | Grep `sk-ant-\|AKIA\|ASIA` in the three files. |
| 9 | MINOR | reports/final-report.md:837-851; README.md:714; docs/deliverables.md:249 | The errata table is presented as the settled approach. The Phase 15 gate disposition G1 (phase-15/human-gate.md:80-81; phase-15/final-report.md:128-130) directs "the summary's A10 row updated to this decision" in a Phase 17 Edit pass, and orchestrator-notes Part B item 1 records the errata as an "Orchestrator default, pending the human's answer". The documents disclose neither the deviation nor the pending decision. The errata content itself is correct (see the list at the end). | A recorded gate disposition is departed from without disclosure. | documentation-engineer (decision: the human) | Read both gate files and orchestrator-notes:174-180. |
| 10 | NIT | reports/final-report.md:141 | The report says "`cases.jsonl` has 696 lines at this commit, one case per line". The file has 696 lines, but only 675 are cases (lines starting `{`); the other 21 are comment or blank lines. :505 and the README say 675. | Precision. | documentation-engineer | Grep counts `^` (696), `^\{` (675) and comment/blank lines (21). |
| 11 | NIT | README.md:743 | The README says "Seven test files hold strings…", but six test files are listed (:745-750). The seventh bullet is archived diffs, not a test file, and the orchestrator scan names six tree files. | Precision. | documentation-engineer | Read the 6 cited lines (all fake values: Q15Support:77, LogRedactionHttpSpec:32, ReadinessSpec:10, AuthHealthSpec:517, LlmSpec:75, LlmTimeoutSpec:51). |
| 12 | NIT | README.md:766 | The Spark jar sum is abbreviated "9b162983...e156f". The log has `9b1629b30a0e…8381e156f` (16-package.log:83). | Typo in a checksum. | documentation-engineer | Read the log line. |
| 13 | NIT | README.md:23 | The README says "(API Gateway, ECS, Neptune, NAT, EMR) was destroyed by the human's toggles-off deploy". That plan destroyed only Neptune 9, network 3 and runtime_compute 19 resources, and the preflight found "no active EMR cluster" (phase-15/human-approvals.md:25-39). | Precision. | documentation-engineer | Read the approvals. |
| 14 | NIT | reports/final-report.md:678, :705 | The report says "Phase 14 baseline, read on 2026-11-24". phase-14/cost-log.md:8-9 says "reported by the human, 2026-11-23", for the period 2026-11-01 to 2026-11-24. | Wrong date. | documentation-engineer | Read cost-log.md:1-20. |
| 15 | NIT | README.md:143, :765; docs/deliverables.md:88 | The Phase 16 clean check is described as "totals 534, 201 and 375". Those are the last 3 of 9 per-project lines (p16-clean-check.log:2941-2943). The run total was 2,775 (evaluation.md:886; final-report.md:494). | A reader may take 1,110 as the size of the suite. | documentation-engineer | Grep in the log. |
| 16 | NIT | reports/final-report.md:29-31, :644 | The marker legend lists "the local command replay" as a FILL, but it is already filled. It leaves out FILL markers that are present (factory counts for phases 16 and 17, provider-console totals, costs before and after credits, the gate confirmation). :644 says the human "fixed the Part A report's `RISKS:` line" in the past tense, but agent-report-documentation-engineer-a1.md:43 still reads "RISKS (defects…". | The legend is stale and one statement is in the wrong tense. | documentation-engineer | Read the cited lines. |
| 17 | NIT | README.md:173-177 | The local fixture run starts from an `app.jar` "copied out with docker cp", and no extraction command is given (disclosed at :191). The cloud sample in 8.4 meets the "exact command" requirement. | The local path cannot be reproduced exactly as written. | documentation-engineer | Read the section. |
| 18 | NIT | docs/deliverables.md:316-318, :331, :365; reports/final-report.md:38-40, :820-821 | Several small gaps. "All 22 demonstration items were recorded" cites no record (its source is the human instruction in orchestrator-notes). The list of resources kept after the toggles-off leaves out SQS, 4 queues (phase-15/human-approvals.md:51). "final-report.md (Phases 09 to 16)": phase-12 has none (Glob). | Precision and citation. | documentation-engineer | Glob and Read as cited. |

FINDINGS BY OWNER
documentation-engineer: 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18
human (decisions only): 1 (whether to add the instructor's own evidence), 9 (errata versus G1)
build-engineer (information only, no defect in the three files): the cause of the doubled test run in 4

WHAT I CHECKED (traced and correct unless listed above)
- Spec coverage:
  - README against "README requirements" (all 19 items present; identity is a marker).
  - README against "Submission logistics" and the 11-step "Reproducing the agentic workflow" list (spec :820-836). Steps 1 to 11 are present; section 5 is the Phase 02 bounded replay.
  - The agent catalog against the 18 role files: `tools` and `model` all match.
  - Deliverables D01 to D20 against spec :2759-2784, and the agent-run evidence mapping against spec :2786-2813.
  - Final report: all 25 sections, in order, in paragraphs, with the reason for each technology.
  - Z4 (replay table), Z6 (labels, A6 wording, negative results, OpenSearch and GitHub Actions stated), Z7 (four categories), Z9 (manifest paragraph) and Z11 (deployed, destroyed, kept).
- Baseline items: the dblp-only AWS runs and the scale-out and scale-in event are stated truthfully. The three-services item is misstated (finding 2).
- Phase table: all 17 commit.txt hashes match the README (full) and the final report (short). Gate decision lines match for phases 00 to 16. The repair-round column sums to 29, consistent with human-factory-counts.csv.
- A10: the quote matches phase-15/human-gate.md:62-66 word for word ($50.80, $27.86, $18.8). $32.0 with tax at 14.9% matches.
- Costs:
  - Posted Nov 23-26: $1.39, $5.00, $3.15, $1.98, total $11.53, about $13.26 with tax.
  - Phase 14 bound $3, then $5, $7 and $9; estimate $9.5 to $10.5.
  - $32.07 baseline. Model spend E $0.2026, D $0.1159, F-api $0.3254.
  - Phase 5 $0.0735 (505,961 tokens in, 45,875 out). Phase 8: 2,970,530 tokens. Phase 9: $0.19.
  - Run estimates $0.55, $0.83 and $1.12 against cost-log figures $0.80, $0.86 and $1.44.
- Phase gates:
  - Phase 4: 4,581 s, 751,715, 69,106 from 22 teams, 15,917,551, 24,606; tiers 56,345, 101,934 and 394,713.
  - Phase 6: 241,088 and 51,427, 1.27M, 88%, diameter 7 from 64 sources, 25,763, 33 invariants, 32 of 32.
  - Phase 7: 1,217,177, 4,725,500, 200 of 200, 1,052, 1,069,310.
  - Phase 8: 9,550 units, 77 calls, 2,964,658 tokens.
  - Phases 12 and 13: plans 160, 193 and 194; 1021 s.
- Phase 14:
  - 8,306,611 vertices and 19,796,466 edges, 12/12, 39 m 21 s, 58 min, 500 vectors.
  - 18 plan rows; base plan sha 675f7bb5…4207.
  - Smoke record: 066ef74, 2026-11-25T22:51:39Z, PASS 6 of 6.
- Phase 15: toggles-off sha d887224b…b412 with 9 + 3 + 19 destroys, 04:45:04Z. Demo smokes VERIFIED, VERIFIED, PARTIALLY_SUPPORTED. Experiment E per-mode counts. 9,500 vectors.
- evaluation.md:
  - Entity resolution: 1.000 (0.912), 0.444 (0.346 to 0.547), 0.615, 0.704, 0.974, 0.800, 0.025, 0.838, 12,002,394, 0.003989, 0.9866.
  - Graph: 2,600,504, 3,209,815, 13 of 200,000, 0.342508 (224 of 654), 0.046603.
  - Retrieval: Wilson bound 0.676.
  - Answers:
    - Replay: 0.901 (0.850 to 0.945), 0.951, 0.968, 0.893, 6 of 21, 0.727, 0.286.
    - Live: 0.853 (20 answers, 9 abstained, 102 claims).
    - AWS: 0.940 (0.921 to 0.957), 0.992 (8 of 973), 155, 636 and 121.
  - Ratings: 12 answers, 3.7, 3.25, 3.4. Agreement 0.896; support rates 0.813 and 0.987.
  - Performance:
    - EMR: 2,453, 3,467, 2,069 s; ratios 1.676 and 2.335; node-hours 2.900 and 2.917; 1,200 s.
    - C: 264.5, 0.2, 37.5 and 360 s.
    - D: 36 of 60 and 168 of 200, 20 gateway 429s, 0.950 (0.910 to 0.973), CPU 22.15%, 17.4 s.
    - F-api: 34.0, 36.2 and 73.7 s; 8 of 60.
  - Factory: 46, 25, 35, 60, 424 with the severity split, 18, and 75 = 32 + 10 + 16 + 1 + 16.
  - Reproducibility: 46 min 52 s, 2,775, 8 and 1, 50, 86 of 86, 18 of 40, checksums 1 of 1 and 6 of 6.
  - Anchors #22, #32, #41, #42, #52, #54, #61, #62, #72, #82, #91, #92, #101, #107, #108, #109, #1011, #9 and #10 all resolve.
- Replay logs:
  - validate-agent-files 675; hook tests 675/672/0/3/0, 85 s.
  - check.sh PASS in 2315 s, all 5 gates; the nine per-project counts; Q15ModelOutputSpec 16; Terraform tests 5 and 4.
  - package.sh PASS in 31 s; image ID 50b2bf83…523a; hadoop and entity-resolution jar sums.
  - Manifest OK. Smoke 24 PASS and 22 FAIL.
  - L10, L11, L13 (nested VERIFIED), L15 REFUSED, L15b, L16 (7 files, 451 insertions).
  - link-check.log: 1,257 links, 1,190 resolved, 0 broken, 67 expected later.
- Errata:
  - INPUTS.sha256:741 pins fff6718a…6266.
  - summary.md lines 12, 313, 359, 395, 413, 422 and 428 hold the cited text, and the 59-line offset is consistent.
  - modules/services/README.md:95-98 and :250 match.
  - archive-evidence.sh:174-181: the extension list includes `yml`.
  - exp-b-scale-2core.json:47 has 56345.
- E03:
  - Every scratch path and file:line in the table matches by Grep (group-1, 2 and 3; repair-01 to 06; 05a, 05b, 05b-2, 05b-3, 05c-1, 05c-2 and 05d), including the quoted phrases and "TOTAL 288 PASS 288" at repair-02:26.
  - Glob finds none of those files anywhere in the working tree.
- K01/K02: the six cited test lines hold fake values, and the README reproduces no key-like string.
- Links: about 90 link targets in the three files exist (files and directories), and the README section anchors and the deliverables anchors into the README resolve. service-limits#api-gateway-30-second-integration-timeout-verdict and spark-driver-collects#known-limits resolve.
- Identity: no email address, no 12-digit number, no home path and no personal name in the three files.
- Counts: review-report files 63 (matches README:297 and the per-phase counts in the deliverables table). Agent reports for phase-01 (17), phase-15 (57) and phase-16 (11). Phase-01 repair records 10.
- Ownership: nothing in the three files rewrites docs/agents.md or CLAUDE.md; constitutional items are routed to factory-engineer.

NOT CHECKED
- Git history. Without a shell I checked only the working tree for the Phase 1 scratch files and key strings, and the K01/K02 "no real key" claim rests on the orchestrator's scan.
- The errata claim "hashed on 2026-11-29, equals the pinned value" (no shell to hash).
- README section 6 version values and the toolchain-file contents (section 4 step 2).
- Each catalog "Expected report" section name against its role file.
- Every carried-item file:line in README section 9.
- The agent-report counts in the deliverables table other than phases 01, 15 and 16.
- Anchors inside other docs.
- The Part B documents, the demo's 22 items, the incident-record diff and the repository-wide secrets scan (Part B reviewer's scope).
- Clean-checkout results (FILL).
```

### Orchestrator notes on Part A (2026-11-29)
- Finding 2 spot-checked: `infra/terraform/modules/runtime_compute/variables.tf:119-168` defines `api`
  (`is_service = true`), `worker` (false), `worker-service` (true) and `loader` (false); the deployment report names
  `worker-service` 19 times.
- Finding 1 spot-checked: `docs/agent-runs/phase-14/decisions.md:618-622` (K28) records the extension as the human's
  relay. The orchestrator's reconciliation difference 9 ("No record of that change is in the repository") was wrong;
  corrected in `orchestrator-notes.md`.
- The two human decisions the reviewer asks for are already made: (a) P17-H5, recorded as an instructor-announced
  extension (Teams), no screenshot; (b) P17-H4, the summary stays frozen with an errata table. The repair round states
  both, and the deviation from the Phase 15 G1 disposition with its reason (the INPUTS.sha256:741 pin).

## Part B (subagent tokens 447,283; 203 tool uses; 872 s)

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 17 Part B, wave B3-r, final review, part B of two (decision Z10). Read-only review of docs/architecture.md, docs/data-lineage.md, docs/threat-model.md, docs/service-limits.md, docs/api.md, docs/runbook.md, docs/demo-script.md, docs/evaluation.md, docs/spark-driver-collects.md and docs/incidents/2026-11-28-f-api-task-stop.md, plus the repository-wide identity and secrets check. Baseline HEAD 7fb89aa with uncommitted working-tree edits.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob only.
TEST RESULTS: The work order reported no test results. I read the B2 replay logs as records, so these are reported, not observed: 25-check.plain.txt ends `RESULT: PASS every gate passed`, and 13-hook-tests.log has `TOTAL 675 PASS 672 FAIL 0 OPEN 3 STALE 0` (DT 102/99/0/3). The B3-t clean-checkout log (docs/agent-runs/phase-17/logs/clean-checkout-check.log) does not exist yet.
VALIDATION RESULTS: All eleven Part A findings (A-1 to A-11) are fixed and match the code. All Phase 16 items (N-2 to N-9, the NOTE, the 10.11 wording) are fixed. Every table value I spot-checked against the frozen CSVs is unchanged. The 30-second verdict holds against the Terraform and the records. In docs/spark-driver-collects.md, 30 or more rows trace correctly to the code and its count of 24 collects, 5 heads, 1 isEmpty and 76 counts is exact. The BedrockLlm.ModelPrefix explanation is accurate. All 22 demo items are mapped. The cleanup order in the runbook is safe. No real secret, email address or account number was found. Twelve minor or nit findings are below.
ASSUMPTIONS: "Phase 11 scale" means critical, major, minor and nit. GitHub slug rules apply to anchors. The demo recording status is the human's statement, as the document labels it.
RISKS: (1) The Grep tool skips folders that git ignores. A repository-root search does not enter docs/agent-runs/phase-15/, phase-16/ or phase-17/, because .git/info/exclude lines 18 to 20 list them (checked: the root search for the "Orchestrator key scan" heading misses phase-17/orchestrator-notes.md). I searched those three folders separately. Any rg-based pre-commit scan must do the same. (2) Other gitignored paths were not scanned (/logs/, experiments/output/, load-tests/output/, experiments/results/raw-large/, *.tfstate, *.tfplan, .env*); they are not committed by default. PNG files were not scanned. (3) The cleanup rehearsal log will be a tee of the masked terminal output, including the full destroy plan. budget_email is `sensitive = true` (envs/course/variables.tf:75, modules/budget_audit/variables.tf:9), so it should print as `(sensitive value)`. I could not observe that, so the orchestrator should scan cleanup-rehearsal.log for "@" before the commit. (4) The default cleanup deletes the graph, rag, curated, raw and artifacts buckets. No record says the instructor approved an archival location. The runbook keeps the evidence buckets, which matches the script's gate, but whether graph exports or vectors count as "evidence required for grading" is the human's call.
MANUAL ACTION REQUIRED: none for this review. Route the findings below.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Optional documentation repair of the minor findings, then B3-r2 (review-report-2.md) after the Monday fill-in.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input or evidence | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| B-1 | minor (outside my scope: Part A reviewer's file, flagged because check 3 asks about every document) | reports/final-report.md:444-447 | "Two limits come from measurement. The gateway has a 30 s integration timeout, which conflicts with the service's synchronous query timeout ([service-limits.md], "Known conflict") ... synchronous queries run near that boundary". The deployed wait is 25000 ms (runtime_compute/main.tf:38, variables.tf:295-304, decision K6), the conflict was never measured, and the heading "Known conflict" no longer exists (Grep: one hit, this line). README.md:725, api.md:110-117 and service-limits.md:157-230 give the correct verdict. | The final report states as live and measured a conflict that the cited document refutes, and its anchor text leads nowhere. | documentation-engineer | Read 438-449; grepped every document for "Known conflict" and "30 s". |
| B-2 | minor | docs/incidents/2026-11-28-f-api-task-stop.md:141-142 and :145 | The services README citations are now correct (modules/services/README.md:95-98 and :250 checked). The other four citations on these lines point into documents Part B rewrote: `docs/api.md:141` is now idempotency text, `docs/runbook.md:229` is the smoke-check table header, `docs/service-limits.md:192` is a blank line, and `docs/api.md:135` is the abstention list. The intended text is now at api.md:155 (staleness), runbook.md:337, service-limits.md:195-196 (P5) and api.md:148-149 (the key is kept). | A reader lands on unrelated text, the same class as Phase 15 N1 (which was MINOR). | incident-responder (citing by section would avoid future drift) | Read each cited line in the current files. |
| B-3 | minor | docs/service-limits.md:150, :152, :153, :154, :252; docs/api.md:71 | The documents say "re-checked" at 7fb89aa, but the runtime_compute/main.tf line numbers are from b29c6ef. At 7fb89aa the integration is at line 289 (not 282, which is the closing brace of `aws_apigatewayv2_api`), the `$default` route at 314 (not 307, which is a `precondition`), and the stage at 321 (not 314). The row at :252 says "Confirmed: ... line 282". | The citations behind the 30-second verdict land on the wrong resources. The substance (no `timeout_milliseconds`) is true. | documentation-engineer | Read main.tf:270-340. |
| B-4 | minor | docs/runbook.md:406-501 (section 9) | The spec's cleanup list (README line 3138-3150) asks cleanup to distinguish networking and load balancers, ECS, EMR, OpenSearch and ECR images. Section 9 never names networking (VPC, subnets, security groups, gateway endpoints), says nothing of OpenSearch (not implemented), and covers EMR and ECS only as "runtime and analytics resources". It does not say ECR images go with `force_delete` (modules/ecr/main.tf:21). Its "base stack only" list at :421-422 leaves out the network parts, SQS, Step Functions, IAM, the budget, CloudTrail and the alarms, which are still in state (infra README:87). It also does not carry the spec's condition that evidence is deleted only after the instructor approves the archive location (infra README:706 does). | Check 7 ("every resource class covered") is only partly met in the runbook. The facts exist in infra/terraform/README.md and in cleanup.sh's DELETE/KEEP listing. No evidence is at risk. | documentation-engineer | Grep of the runbook for OpenSearch, VPC, network, NAT, load balancer, ECS, EMR and ECR: none in 406-501 except ECR at :421. |
| B-5 | minor | docs/runbook.md:473 | `archive-evidence.sh --phase 17 --label cleanup --include DIR/inventory-before.txt --include DIR/inventory-after.txt` does not override `--records-dir` or `--plans-dir`. The script always copies `/tmp/scholarchain-records/*-record.json` and `/tmp/scholarchain-plans/*.record` and `*.txt` when those folders exist (archive-evidence.sh:60-61, :193-214). | The D20 evidence folder would also hold every leftover record and plan text, not "the two inventories" as the text says. They are redacted, so there is no leak. If any swept file trips the leak check, nothing is archived (fail-safe). Fix: add `--records-dir` and `--plans-dir` pointing to an empty folder. | documentation-engineer | Read archive-evidence.sh in full. |
| B-6 | nit | docs/runbook.md:113 | "in two blocks (`test`, then `contractTests`)". In 25-check.plain.txt the nine totals appear at :1453-3133 (test), then the contract tests at :3162 ("Total 50 ... Ignored 1"), then the nine totals again at :5158-6050 (the second test pass that Phase 16 recorded). The 50 contract tests are not mentioned. | The replay record mislabels the log. | documentation-engineer | Grep for "Passed: Total". |
| B-7 | nit | docs/runbook.md:69 | "The human did this in commit `b29c6ef`". Every manifest has `approvedCommit` ec167a28 (experiments/manifests/*.json:6), re-pinned in Phase 15 (commit 69d41a6; exp-e2rep-collection.md:187). The first pin was a35a919 (d1-d3-planning.md:30). | Stale fact. | documentation-engineer | Grep of the manifests and the phase-15 reports. |
| B-8 | nit | docs/runbook.md:131, :416-427 | The plan.sh usage line leaves out `--neptune-instance-class` and `--emr-core-nodes` (plan.sh:102, :107), which step 6 (:190) and the failure table (:328) use. Section 9 says "Needs ... Order:" twice, with an unrelated paragraph between the two. | Editing slip. | documentation-engineer | Read. |
| B-9 | nit | docs/spark-driver-collects.md:66, :137, :26 and :276-279 | (a) The ExportIo.scala:161 row cites ExportSpec.scala:180 (`evidenceShards = 0`); the CSV check is :181 (`csvRowsPerFile = 0`). (b) "r is bounded by pairCount, poolSize and sampleSize" leaves out the optional `benchmark.pairsFile`, whose pairs add BFS roots with no configured cap (PathsJob.scala:248-266, :293-296). This is executor-side only. (c) Only the 3 explicit broadcast hints are listed. Production leaves Spark's default `spark.sql.autoBroadcastJoinThreshold` in force (no setting in modules/spark/src/main or scripts/), so any join side under the threshold also passes through the driver. The tests turn it off (Fixture.scala:453). | Precision only. The invariant statement stays true. | documentation-engineer (spark-engineer if a cap is wanted) | Read ExportSpec:177-183 and PathsJob:233-300; Grep for autoBroadcast. |
| B-10 | nit | docs/service-limits.md:200 | "The deployed per-question latencies were 8 to 27 s". The 8 is a p50 (graph T 7.97 s, e-per-mode-group.csv:3), not a minimum. The cited tables give only maxima. | Misleading range. | documentation-engineer | Read the two phase-15 derived CSVs. |
| B-11 | nit | docs/demo-script.md:56 | Rule 7 gives "a gateway cut at 30 seconds" as an example of a negative result to report. None occurred (service-limits.md:188-191). | It could suggest a cut happened. | documentation-engineer | Read. |
| B-12 | nit | docs/evaluation.md:1209 | 10.8 says "the run ID carried in the records changes the sizes even when the content is equal". 8.3 (:1012-1013) says the same more carefully ("compressed size ... otherwise equal"). | Wording. | documentation-engineer | Read. |

FINDINGS BY OWNER
- documentation-engineer: B-1 (Part A reviewer's file), B-3, B-4, B-5, B-6, B-7, B-8, B-9, B-10, B-11, B-12
- incident-responder: B-2
- spark-engineer (only if the human wants a cap or a test): B-9 (b) and (c), and the five known limits already listed

CHECKED (with evidence)
1. **A-1 to A-11: all fixed.**
   - A-1: architecture.md:200 draws `OBS -.->|CloudTrail trail| LOG` (budget_audit/main.tf:58; emr/main.tf:43 for EMR to LOG).
   - A-2: runbook.md:232, :335, :338, :392-399; api.md:77-80.
   - A-3: runbook.md:343.
   - A-4: runbook.md:42-48 and :466-478 (cleanup.sh:106, :109-112, :122-159; archive-evidence.sh:60).
   - A-5: runbook.md:187 and :194-198 (infra README:594, :645).
   - A-6: api.md:237 and threat-model.md:321-323 (services README:174-186).
   - A-7: api.md:162.
   - A-8: architecture.md:289-293.
   - A-9: architecture.md:47.
   - A-10: service-limits.md:197-200 (phase-09 human-gate.md:31, labelled local).
   - A-11: runbook.md:67 (infra README:854).
2. **Phase 16 N-2 to N-9, the NOTE and 10.11: all fixed.**
   - N-2: evaluation.md:744-773. I read 3 of the cited lines.
   - N-3: evaluation.md:1051-1052.
   - N-4: evaluation.md:819 (evidence-4-reports.csv:14-15).
   - N-5: evaluation.md:490.
   - N-6: evaluation.md:672 and :813.
   - N-7: evaluation.md:933-939.
   - N-8: evaluation.md:95-96 (cost-log:58-59).
   - N-9: evaluation.md:448.
   - NOTE: the alternative explanation is labelled unverified beside the part-file explanation at :1008-1019 and :1202-1210.
   - 10.11: :1249 says "known limits, not fixed in Phase 17". The 1.5 N-1 text matches incident record :70 and :118.
   - Values spot-checked against frozen files, all equal: d-per-level, emr-runs, cost-per-run, f-recovery, plot-c-markers and aws-by-source. The link check log shows 0 broken. All 27 in-page anchors match their headings.
3. **30-second verdict: correct.**
   - Terraform: runtime_compute/main.tf:38 sets the env var; variables.tf:295-304 defaults it to 25000 and validates it below 30000; envs/course/variables.tf:155-164 and main.tf:286 pass it through; scholarchain.conf:209 maps it; integration :289-312 has no `timeout_milliseconds`.
   - Records: phase-14 decisions.md:47 (K6); exp-d collection report :99 (api:6 sets 25000); phase-15 summary.md:216, :219 and :263; derived d-per-level.csv (22.97, 19.98, 27.34) and e-per-mode-group.csv (27.05).
   - api.md, architecture.md:353-357, runbook.md:242-247 and :323, threat-model.md:356-361 and :525, demo-script.md:246-248 and :420, and README.md:725 no longer state the conflict as live. Only final-report.md does (B-1).
4. **docs/spark-driver-collects.md: accurate.**
   - Every `.collect()` (24), `.head()` (5), `isEmpty` (1), `.count()` line (76) and `broadcast` (3) in modules/spark/src/main was grepped.
   - Rows read in code: BridgesJob 111; CanonicalBuilder 82, 535, 572; CoauthorGraphBuilder 34, 43, 183, 189; CommunitiesJob 131, 263, 270, 276; ComponentsJob 95, 152, 179, 192, 199, 205; KCoreJob 116, 150, 159; PathsJob 121, 221, 290, 331, 420, 425, 459; SemanticSummaries 482; TemporalComparison 233, 260; ExportIo 74, 86, 131, 161, 192; Rejects 10, 18, 54.
   - Config lines 193-197, 202, 208, 214, 216 and 218 checked. r4 manifest :449, :533-535 and 143 job8 entries checked; 08-export-report :8, :12 and :16 checked.
   - No collectAsList, take, first, toLocalIterator, countBy, top, takeOrdered or reduce on a Dataset or RDD. No collect of a graph table, BFS rows or a path set. The invariant is stated truthfully, and the data-sized collects are known limits.
5. **ModelPrefix: accurate.** Llm.scala:198-238 (Bedrock), :133-137 and :171/:184 (the Anthropic path is `identity`); defaults.conf:92 and :103; scholarchain.conf:87-88; Configuration.scala:816; Synthesis.scala:123.
6. **Demo script: complete.** The spec's 22 items (README:2892-2917) are each mapped. The LIVE items are said to be recorded before the toggles-off, as the human's statement (block C is in phase-15 decisions.md:385-391). The account-ID cropping rule is rule 1. The video link is a `[HUMAN B4]` marker (lines 9, 72 and 429).
7. **Cleanup section of the runbook.**
   - Order: archive, then list-only rehearsal, then the default destroy. `--delete-evidence-buckets` is not planned. The state bucket is kept (bootstrap/main.tf:33). The evidence buckets are kept (cleanup.sh:263-264, :400-402; envs/course/main.tf:91).
   - Outputs: out-dir /tmp/scholarchain-cleanup; raw plan texts are not archived; KMS (no aws_kms resources); secrets with no recovery window (iam/main.tf:60).
   - The p15-w2 DynamoDB export is dated 2026-11-28T16:43Z, after the demo.
   - No step destroys evidence. Gaps are B-4 and B-5.
8. **Identity and secrets: no real secret, email address or account number found.**
   - Scope: the repository root, plus phase-15/16/17 searched separately. Patterns: AKIA/ASIA plus 12 or more characters, `sk-ant-`, private key headers, `pa-` Voyage keys, `ghp_`, `github_pat_`, `xox`, Bearer, `aws_secret_access_key`, email addresses, 12-digit numbers, ARNs and ECR registry hosts.
   - Only known or explainable hits:
     - The listed sentinels.
     - Fake Voyage keys, not on the orchestrator's list: `[Voyage key prefix]SENTINEL-q15-…` (tests/adversarial/Q15Support.scala:80; phase-09/diff-tests.patch:2582) and `[Voyage key prefix]THIS-VOYAGE-VALUE-MUST-NEVER-APPEAR-…` (modules/rag/src/test/.../ReadinessSpec.scala:11; phase-10/diff-rag.patch:2106).
     - The public AWS SigV4 documentation example secret `[the AWS documentation's example secret access key, ending EXAMPLE…KEY]` (scripts/smoke-test.sh:168).
     - Placeholder account 111111111111 (AuthHealthSpec.scala:61, :282; IdempotencySpec.scala:100-101; phase-10/diff-services.patch:4591, :4812, :5759, :5760).
     - The RFC 4122 example UUID tail 446655440000 (Phase10Spec.scala:362; phase-10/diff-core.patch:2091).
     - The 000000000000 and 123456789012 placeholders.
     - Email-shaped text: `noreply@anthropic.com` (Co-Authored-By trailer, phase-15/human-batch-1.md:49, :65), `user@github.com` and `git@github.com` (Phase5Spec.scala:176-178; phase-05 patch :805-807), `@example.invalid` placeholders, and file names such as `query-planner@1.md`.
     - Restored hash fragments 635323300444, 445287680577 and 872354793179 (phase-16, accepted at its gate, human-gate.md:36-38).
     - The OS username in paths: docs/agents.md:460, .claude/hooks/guard-dangerous.sh, cases.jsonl, and 58 occurrences in 12 phase-17 files (logs/replay/25-check.log 14, 25-check.plain.txt 14, 16-package.log 7, agent reports). This is the class accepted at the Phase 16 gate.
     - The destroyed API ID in phase-14 smoke-record.json:4 (not a secret).
9. **Links.** All anchors in scope resolve, including spark-driver-collects.md#known-limits and service-limits.md#api-gateway-30-second-integration-timeout-verdict. The relative links in scope resolve (link-check.log shows 0 broken). The only links that do not resolve yet are the expected phase-17 logs (clean-checkout-check.log, cleanup-rehearsal.log) and the release manifest.

NOT CHECKED
- README.md, docs/deliverables.md and reports/final-report.md, except where check 3 led me (B-1).
- Every number in data-lineage.md, threat-model.md and architecture.md; I sampled them (anchor D, the Phase 14 deploy and plan hashes, counts).
- The PNG plots, file hashes (no shell), and the SHA256SUMS replay.
- Whether a Terraform destroy plan shows a sensitive email as `(sensitive value)` (see RISKS 3).
- The B3-t clean-checkout result, the Monday fill-in and the release manifest (not yet written).
- The authors' reports (not used, as instructed).

Relevant paths: /home/majorandres/scholarchain/reports/final-report.md, /home/majorandres/scholarchain/docs/incidents/2026-11-28-f-api-task-stop.md, /home/majorandres/scholarchain/docs/service-limits.md, /home/majorandres/scholarchain/docs/api.md, /home/majorandres/scholarchain/docs/runbook.md, /home/majorandres/scholarchain/docs/spark-driver-collects.md, /home/majorandres/scholarchain/docs/evaluation.md, /home/majorandres/scholarchain/docs/demo-script.md, /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/main.tf, /home/majorandres/scholarchain/scripts/archive-evidence.sh, /home/majorandres/scholarchain/scripts/cleanup.sh, /home/majorandres/scholarchain/.git/info/exclude
```

## Combined verdict (orchestrator)
**REQUEST_CHANGES.** Part A: REQUEST_CHANGES (2 MAJOR, 6 MINOR, 10 NIT). Part B: APPROVE (6 minor, 6 nit). B-1 is the
same defect as Part A finding 3. One repair round follows (Z10): documentation-engineer for Part A 1 to 18 and B-1,
B-3 to B-12; incident-responder for B-2. Then `review-report-2.md`.

Orchestrator notes on Part B:
- Part B RISKS (3): the cleanup terminal logs are scanned for `@` before they are written into the documents.
- Part B RISKS (4): the default cleanup deletes the regenerable buckets (raw, curated, graph, rag, artifacts); the
  human decided the cleanup at the Phase 15 gate (G1, held) and runs it now (P17-H6). Raised with the human.
- Part B check 8: two more fake key families (Voyage-style `…SENTINEL…` and `…THIS-VOYAGE-VALUE…` values) and the public
  AWS SigV4 documentation example secret in `scripts/smoke-test.sh:168`; the README security section is extended in
  the repair round to name them by file:line without reproducing them.
