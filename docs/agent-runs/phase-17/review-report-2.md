# Review report 2, Phase 17 Part B (B3-r2, re-review after repair round 1; code-reviewer, two parts)

Saved by the orchestrator on 2026-11-29; only the harness's two-space indent was removed, with one disclosed
redaction: Part B finding 1 quoted the surviving first and last three digits of the account number from the
shortened Terraform IDs; they are replaced here by `[3 digits]`, so this file does not carry them. No other text was
changed. Part A covers README.md, docs/deliverables.md, reports/final-report.md and the release manifest; Part B the
other documents, the incident record and the identity state of this folder.

## Part A (subagent tokens 407,299; 109 tool uses; 673 s)

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 17 Part B, re-review after repair round 1 (decision Z10), Part A of two. Read-only review of README.md, docs/deliverables.md, reports/final-report.md and reports/releases/release-manifest.json (new), uncommitted working tree on HEAD 7fb89aa. Covers: resolution of review-report.md Part A findings 1 to 18 and B-1; the cleanup, cost and clean-checkout fill-ins against their records; the release manifest traced to its sources; remaining markers; links; new defects.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob. Grep skips the git-excluded folders phase-15, phase-16 and phase-17 when it searches from the repository root, so I searched those folders directly.
TEST RESULTS: Reported, not observed. From agent-report-test-engineer-b3t.md: `sbt -batch clean check` on a git archive of 7fb89aa, 2026-11-29 19:12:34Z to 19:54:18Z, exit 0. One pass: 2,775 tests, 0 failed, 0 errors, 8 skipped, 1 ignored. Contract tests: 50 passed, 1 ignored. Log sha256 cbd3920c…34da4, 5,843 lines. docs/agent-runs/phase-17/logs/clean-checkout-check.log is not in the repository yet. That is expected (the human copies it) and is not a finding.
VALIDATION RESULTS: 1 MAJOR, 4 MINOR and 7 NIT findings, all verified against the files. Prior findings: 16 RESOLVED, 2 PARTLY (4 and 16), 0 NOT RESOLVED. B-1 is RESOLVED. I traced more than 60 manifest values to their sources (list below). All of them match, apart from the gaps in findings 2, 3 and 11. The manifest and the three documents contain no account ID, email address, key-shaped string, ARN or endpoint host.
ASSUMPTIONS: The log copies under docs/agent-runs/phase-17/logs/ are the human's verified copies (orchestrator-notes P17-H2 and P17-H7). The Phase 11 scale applies (critical, major, minor, nit). A historical mention of the earlier plan to clean up on Monday 2026-11-30 is not counted as a wrong cleanup date when the same sentence gives 2026-11-29.
RISKS: Finding 1 leaves two `[P17 FILL` markers in graded files, against the work-order rule that none may remain. One of them sits in the README section where a grader looks for the clean-checkout result. The release manifest under-reports four kinds of field as "without record" although archived records hold them (finding 2). Nothing in it is invented. I recomputed no sha256 value (prompts, Phase 17 logs, billed-totals.md, dataset-manifest.yaml, the manifest itself), because I have no shell.
MANUAL ACTION REQUIRED: none from this review. Route the findings below. The human decides whether a text-only fix of finding 1 is made before the gate, since no further repair round is planned. The fix needs no new evidence.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Fix finding 1 (two text edits by documentation-engineer, from evidence already in the repository). Then the orchestrator's pre-commit scan, the human's B4 edits and the Phase 17 human gate. The minor and nit findings do not block the gate.

VERDICT: REQUEST_CHANGES

The only blocking item is finding 1 (MAJOR). Every other finding is MINOR or NIT and does not block the gate.

RESOLUTION OF PRIOR FINDINGS (review-report.md Part A 1 to 18, Part B B-1)

| # | Status | Where now | Evidence |
|---|---|---|---|
| 1 deadline | RESOLVED | README.md:26, :854; reports/final-report.md:69-72 | K28 is cited and matches phase-14/decisions.md:618-622, phase-14/final-report.md:66 and reports/deployments/2026-11-23-course.md:78. All three places say it is the human's relay of a Teams announcement and that no screenshot is in the repository (P17-H5). The old "No instructor record" sentence and its marker are gone. |
| 2 service count | RESOLVED | final-report.md:447-457, :802; README.md:828; deliverables.md:195-203 | Two ECS services (`api` and `worker-service`), two one-off task definitions (`loader` and `worker`), three ECR repositories. Checked against runtime_compute/variables.tf:119-170 (is_service true for api and worker-service, false for worker and loader), ecr/variables.tf:9 (api, worker, loader) and phase-15/human-approvals.md:27. The baseline judgment is left to the human in all three files. "One deployed service, not three" is gone (Grep: 0 hits). |
| 3 30 s gateway timeout | RESOLVED | final-report.md:463-469 | States the "refuted for the deployed configuration" verdict and links service-limits.md#api-gateway-30-second-integration-timeout-verdict (heading at service-limits.md:157). "Known conflict" has 0 hits. |
| 4 doubled test run | PARTLY | Fixed at README.md:143, :779 and final-report.md:526-527 | README.md:783 (row L7) still says "The `test` task runs twice (`test`, then `contractTests`)". See finding 5. |
| 5 ceiling sum | RESOLVED | README.md:584 | 20.50 USD, citing L15b log line 13; the 14.25 figure is marked stale. |
| 6 commit 7fb89aa | RESOLVED | README.md:15; deliverables.md:8-10 | Matches phase-16/commit.txt (97093696…) and .git/refs/heads/master (7fb89aa58ad7…). |
| 7 tier-tiny | RESOLVED | final-report.md:113-118 | dataset-manifest.yaml:86 and :116, enrichment-coverage.md:75 and datasets/README.md:26 all hold the sampled-tier text. |
| 8 key strings in the final report | RESOLVED | final-report.md:552-561 | Grep for the Anthropic, AWS, Voyage, GitHub and private-key prefixes finds 0 hits in all four files. |
| 9 G1 deviation | RESOLVED | final-report.md:896-901; README.md:722; deliverables.md:258 | Citations checked: phase-15/human-gate.md:80-81 and phase-15/final-report.md:128-130. P17-H4 and the INPUTS.sha256:741 pin are stated. |
| 10 696 versus 675 | RESOLVED | final-report.md:151-152 | 696 lines: 675 cases plus 21 comment or blank lines. |
| 11 "seven" test files | RESOLVED | README.md:751-758 | Now "Six test files", and six are listed. See finding 4 for a missing line. |
| 12 Spark jar sum | RESOLVED | README.md:780 | `9b1629b30a0e...8381e156f` matches logs/replay/package/package-record.json:20. |
| 13 toggles-off scope | RESOLVED | README.md:23 | Neptune 9, network 3 and runtime_compute 19; no active EMR cluster (phase-15/human-approvals.md:25-27, :39). |
| 14 cost-log date | RESOLVED | final-report.md:704 | "reported by the human on 2026-11-23", citing cost-log lines 8 and 9. |
| 15 clean-check total | RESOLVED | README.md:143, :779; deliverables.md:89 | Now "2,775 tests in all". |
| 16 legend and tense | PARTLY | The tense is fixed at final-report.md:671 | The legend at final-report.md:29-34 is stale again after the fill-in. See finding 6. |
| 17 docker cp | RESOLVED | README.md:173 | The exact form from the Dockerfile path, labelled "Not replayed as a separate step". |
| 18 citations | RESOLVED | deliverables.md:330-331, :348 (SQS 4 queues), :392 ("Phase 12 has none"); final-report.md:40-43 | Citations checked. A related overstatement in README.md:23 is finding 8. |
| B-1 | RESOLVED | final-report.md:463-469 | Same fix as finding 3. |

NEW FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input or evidence | Impact | Owning agent | Blocks the gate? |
|---|---|---|---|---|---|---|
| 1 | MAJOR | README.md:143; docs/deliverables.md:420 | Two `[P17 FILL` markers remain. (a) README.md:143 reads "The clean-checkout `sbt clean check` of the code commit is test-engineer's wave B3: **[P17 FILL: clean-checkout test counts]**", although README.md:779 (row L3) already gives the counts. agent-report-documentation-engineer-b1-final.md:103 claims "no clean-checkout markers remain". (b) docs/deliverables.md:420, the Phase 17 row of the D03 evidence table, has "`logs/` (**[P17 FILL: the Phase 17 logs]**)". The same row is stale in other cells: "Part B reports are added as the waves finish", "the final review is wave B3", "the clean-checkout run is wave B3" and repair records "none yet". The folder now holds the B0 to B4 reports, review-report.md, agent-report-test-engineer-b3t.md, the repair-01 reports, billed-totals.md, final-report.md and evidence/p17-final/ (Glob). | Breaks the work-order rule "no `[P17 FILL` marker may remain" and the Part B fill-in decision. A grader reading README section 2, "Build and test from a fresh clone", finds a placeholder where the first item of the spec's final gate ("sbt clean check succeeds from a clean checkout") is documented. The D03 row misstates what the Phase 17 folder holds. Fix: replace (a) with the facts of README.md:779, or a pointer to them. Fill (b) from a listing of the folder. | documentation-engineer | Yes. Text-only fix; no new evidence needed. |
| 2 | MINOR | reports/releases/release-manifest.json:520-531 (items for applyOutcome, plan 15 revisions, loader revisions and schema versions); reports/final-report.md:921, :923, :924, :927 | Asked whether every `fieldsWithoutRecord` entry is really without a record: four are not. (i) `applyOutcome` is null for 13 approved plans, and final-report.md:924 says "whose apply result no archived record states". But reports/deployments/2026-11-23-course.md:38-48 and :52 (Plans table, "Applied" column) records the result of plans 1 and 3 to 11 (for example plan 3 "FAIL, lastStep apply"; plan 11 "PASS, lastStep done") and of p14-toggles-off-14 ("PASS, lastStep done, … deploy-record.json read"). The manifest itself cites that report for plans 12 and 13. (ii) Loader task-definition revisions ("not in any record read"; final-report.md:923): the archived plan texts hold them. They are loader:1 to :4 in p14-k30-runtime-on-13.txt:343, p14-toggles-off-14.txt:1243, p14-k33-runtime-on-16.txt:318 and p14-toggles-off-17.txt:1243, and loader:5 and :6 in p15-w1-toggles-off.txt:1243 and p15-w2-toggles-off.txt:1243. (iii) Plan 15's revisions: `scholarchain-course-api:3` and `worker-service:3` appear in p14-k33-runtime-on-16.txt:268 and :279, the same "state before" method the manifest uses for plan 16. Only plan 15's digest truly has no record. (iv) Schema version IDs ("versions are read from file names only"; final-report.md:927): every schema file declares its version in `title` (`answer@1`, `answer@2`, `evidence-bundle@1`, `query-plan@1`, `semantic-context@1`), and Assets.scala:72-79 reads and enforces it, the same mechanism as the .md first line that the manifest does record. | The manifest is incomplete in fields that records support, and the final report states as fact that those records do not exist. Nothing is invented, and the gaps are disclosed. Z9 says a field with no record is left empty, but these fields have records. | documentation-engineer | No |
| 3 | MINOR | reports/releases/release-manifest.json:20 (`testsPassedOnePass`), with :24 | The manifest reports `testsPassedOnePass: 2775` next to `skipped: 8`. agent-report-test-engineer-b3t.md:25 and :27 give Passed 448 (of 450) and Passed 457 (of 463). The passed count is therefore 2,767, and 2,775 is the sum of the Total lines. README.md:779, deliverables.md:89 and final-report.md:518 correctly say "2,775 tests … 8 skipped". | Mislabels a Z9 "test counts" value. Passed plus skipped (2,783) exceeds the total. | documentation-engineer | No |
| 4 | MINOR | README.md:751-765; reports/final-report.md:557-558 | The README's list of key-shaped fake values omits a Voyage-style fake value at modules/services/src/test/scala/org/scholarchain/services/AuthHealthSpec.scala:518, and its archived copy at docs/agent-runs/phase-10/diff-services.patch:5048. Grep for that prefix in quotes finds exactly six places: the four listed and these two. The README lists line 517 of the same test but not 518. final-report.md:557-558 says "the README names every place by file and line". | A scanner hit (autograder K01/K02) on line 518 has no matching entry, and the final report's completeness claim is false. The value is fake, so nothing is exposed. | documentation-engineer | No |
| 5 | MINOR | README.md:783 (row L7) | Residual of prior finding 4. The row says "The `test` task runs twice (`test`, then `contractTests`)". README.md:143 and :779 and final-report.md:526-527 correctly attribute the second pass to `markTestRun`; the `contractTests` block is a 50-test `testOnly`. | The README contradicts itself on the cause of the doubled run, which is an observation for build-engineer. | documentation-engineer | No |
| 6 | NIT | reports/final-report.md:29-34; docs/deliverables.md:16-17 | Residual of prior finding 16. final-report.md:29 says "Two kinds of marker are visible in this file. `[P17 FILL: ...]` marks …", but no `[P17 FILL` marker remains in the file (Grep). Both legends also contain the literal string `[P17 FILL`, so a grep-based residual-marker check will hit them. | The legend is stale and false. | documentation-engineer | No |
| 7 | NIT | README.md:796 (row L20) | The row says the 67 expected-later targets "under `docs/agent-runs/phase-17/logs/` and `reports/releases/release-manifest.json` … do not exist yet". The manifest and the logs exist now (Glob); only clean-checkout-check.log is missing. | Present-tense claim now stale. | documentation-engineer | No |
| 8 | NIT | README.md:23 | "All 22 demonstration items were recorded before the toggles-off, on the human's statement." The human's statement (orchestrator-notes.md:155) is that the LIVE segments were recorded before the toggles-off. demo-script.md:405-414 says the item 22 video shows the cleanup records of 2026-11-29. deliverables.md:330-333 and final-report.md:40-41 state it correctly. | Overstates the cited statement. | documentation-engineer | No |
| 9 | NIT | docs/deliverables.md:429-430 | "The manual edits include the human's own typing of the name". The name was written by documentation-engineer on the human's instruction (P17-H3, orchestrator-notes.md:332-333; agent-report-documentation-engineer-repair-01.md, row "Name P17-H3"). final-report.md:671 lists only "the name given for the README (P17-H3)" as the human's. | Contradicts the final report's Z7 manual-edit record. | documentation-engineer | No |
| 10 | NIT | README.md:627; docs/deliverables.md:342; reports/final-report.md:871-872 | Each links archive-record.json for "RunLedger 113 items and EvidenceBundle 787 items, both truncated=false". That file has 13 lines and holds no counts. The counts are at dynamodb/RunLedger.json:7583 and EvidenceBundle.json:16467 ("Count"). truncated=false comes from the human's account (orchestrator-notes.md:374-375). | A reader who follows the link cannot find the cited numbers. | documentation-engineer | No |
| 11 | NIT | reports/releases/release-manifest.json:50 | "One image was pushed under three repository tags in every run". The manifest's own plan 15 entry has a null digest (no record), so "every run" goes beyond the records (deployment report :22, :24, :198; p15 deploy stdout :38-118; deploy-record-p15-w2-runtime-on.json:15-27). | A small inference in a file whose rule says "nothing … by inference". | documentation-engineer | No |
| 12 | NIT | reports/final-report.md:671 | "Still to come at wave B4" omits the human's copy of logs/clean-checkout-check.log. README.md:779, deliverables.md:89, final-report.md:518 and the manifest's finalTest.log (`inRepository: false`, copy pending) all depend on that copy. | The human's checklist is incomplete. | documentation-engineer | No |

FINDINGS BY OWNER
documentation-engineer: 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12
human (decision only): whether the text-only fix of finding 1 is made before the gate, since no further repair round is planned.

CHECK 2, FILL-INS AGAINST THEIR RECORDS (all pass, apart from the findings above)
- Billed totals (billed-totals.md):
  - Same figures in README.md:696, deliverables.md:280-283 and :319-323, final-report.md:730-744 and manifest:506-519: AWS $50.87; by service $31.05, $6.90, $2.92, $1.55 and $1.88, total $44.30, plus $6.57 tax; Anthropic $0.95; Voyage $0.00.
  - Strict basis $51.82: A10 NOT MET.
  - Project-only about $18.9 for AWS, about $19.85 with the API costs. Each place says the instructor has not agreed to that exclusion.
  - Credits (A11): $49.43 of $50.00 applied, about $1.44 out of pocket.
  - The lag caveat and "final only in December" are present in all four files.
- Cleanup and D20:
  - Inventories: inventory-before.txt has 189 lines, inventory-after.txt 39, will-delete.txt 150, will-keep.txt 13.
  - The after inventory is lines 10-22 (13 resources of module.data_lake_evidence) plus 26 data sources.
  - cleanup-final.log: :1036 and :1054 (0/16/0), :1102 ("11 changed"), :7866 (0/0/150), :8240 ("150 destroyed"), :8419-8421 (RETAINED and RESULT).
  - cleanup-rehearsal.log: :213, :1054, :7671 and :7687.
  - post-cleanup-check.log:1 reads 2026-11-29T19:40:18Z. All four files say 19:40 UTC.
  - "11 changed of 16 planned, the other 5 not confirmed identical" is stated as observed in all four files.
  - Each retained resource is explained, and so are the state bucket, the absence of a KMS key and the zero secrets.
  - The three leftover records (commit e7930203…, 2026-11-23) are labelled "not Phase 17 runs" in all four files.
- Clean checkout: the facts match agent-report-test-engineer-b3t.md, including the equality with Phase 16. The one exception is the label in finding 3.
- Cleanup date: all four files give 2026-11-29 as the date the cleanup was done. README.md:612 and final-report.md:39 and :870 also say it was "planned for Monday 2026-11-30". That is accurate history, so I did not count it as a finding. The orchestrator can drop the phrase if the rule is meant literally. The deadline mentions (README.md:26, :854; final-report.md:70-71) are correct.

CHECK 3, RELEASE MANIFEST: VALUES TRACED (hashes not recomputed)
- codeCommit 7fb89aa58ad7… matches .git/refs/heads/master.
- finalTest: start and end times, exit 0, 5,843 lines, log sha256, the nine per-task totals, contract 50 passed and 1 ignored, and the marker line all match agent-report-test-engineer-b3t.md. The passed-count label is finding 3.
- All 26 approved plan sha256 values match:
  - Phase 14 plans 1-10 and 13-17 match phase-14/human-approvals.md:8-17, :161, :175, :187, :202 and :216.
  - Plans 11 and 12, and the unapproved fb752217…, match the plan records p14-ap7-analytics-on-11.record:13, p14-ap7-runtime-on-10.record:13 and p14-k29-runtime-on-12.record:13. The approvals file holds short forms of these three.
  - All 9 Phase 15 plans match phase-15/human-approvals.md:5, :23, :58, :85, :139, :148, :188, :203 and :215.
  - Plan counts and commits match the deployment report Plans table.
- Image digests:
  - 2f443083… and 030ace35… match the deployment report :22 and :24.
  - c12349c7… matches the deployment report :198 and :502.
  - 7f7053dc… matches deploy-stdout-p15-w1-runtime-on.log:38, :71 and :118.
  - d6475ae0… matches deploy-record-p15-w2-runtime-on.json:15, :21 and :27, and equals p15-w2/records/package-record.json:27.
- Task-definition revisions api:1, :2, :4, :5 and :6 match their sources. Toggles-off start and end times and "before" revisions match the three deploy records. Repository names match the deployment report :198 and :570 and ecr/variables.tf:9.
- Local package of 7fb89aa (dirty tree, image ID 50b2bf83…, three jar sha256 values and byte sizes) matches logs/replay/package/package-record.json. The jars are equal to those of p15-w2/records/package-record.json:10-20.
- Datasets:
  - dataset-manifest.yaml: dblp XML and DTD sha256 and bytes (:91-98), snapshot (:58, :71), licence (:65), rule dblp-subset-v3 (:109), all four tiers' works, bytes and sha256 (:120-123).
  - OpenAlex, Crossref and ORCID data and index sha256 and record counts (:228-236, :324-332, :424-432), and the three rule IDs (:195, :290, :395).
  - manifestSha256 b7c3d745… equals pipeline-record.json:11 of runs A, B 2-core and B 4-core.
- Run IDs:
  - Phase 14 pipeline 4ea6eb3c… (pipeline-record.json:9), graph 9177977c… (phase-14/final-report.md:29), execution name, 39 m 21 s and 1,043 exports (phase-14/final-report.md:27-34).
  - A, B 2-core and B 4-core pipeline and graph IDs match their pipeline-record.json:9 and summary.md:74 and :106-107.
  - All 9 experiment run folders and results match summary.md:24-32. Plan 19 "refused" matches phase-15/final-report.md:27.
- Models: every value matches scholarchain-defaults.conf:89-135. It has no temperature key (Grep: 0).
- Prompts: 8 files, matching the Glob of prompts/. Version IDs on the first lines (query-planner@1, answer-synthesis@1, @2). Assets.scala:43 and :45 load the v1 planner and the v2 synthesis prompt.
- Evidence entry counts: 45, 6, 44, 29, 267, 42, 6, and result sums 12, 88 and 1,814 (Grep line counts). Phase 16 SHA256SUMS b7caaad4… matches phase-16/final-report.md:7-8.
- The 46 Phase 17 log entries equal the 46 files under logs/ (Glob). The B4 agent report's "49" is wrong, but the manifest is right.
- fieldsWithoutRecord: items 1, 2, 7, 8 and 10 really have no record, and item 4 is disclosed correctly (taken from a report, not a deploy record). Items 3 (revisions only), 5, 6 and 9 have records (finding 2).
- Filled by inference: only images.note (finding 11). The plan 16 revisions are directly observed in the deployment report :198 and :503.
- Identity scan of all four files: no 12-digit number, ARN, amazonaws or execute-api host, email address, home path, or Anthropic, AWS, Voyage, GitHub or private-key prefix. Every "@" is a version tag, `recall@k`, a package pin or curl's `@file`.

CHECK 4, REMAINING MARKERS
- README.md:
  - :3 university email (Z3): correct.
  - :22, :580, :836, :849 video link: correct.
  - :27, :823, :843 repository URL: correct.
  - :28, :241, :823, :844 final tag name: correct.
  - :91 Phase 17 accepted commit: correct.
  - :143 `[P17 FILL: clean-checkout test counts]`: must not remain (finding 1).
- docs/deliverables.md:
  - :16 FILL legend: stale (finding 6). :18 HUMAN B4 legend: correct.
  - :35 repository URL; :36 final tag; :77 Phase 17 gate and commit; :329 video; :420 Phase 17 gate and commit: correct.
  - :37 "instructor access to the private repository": a real D01 human step (the spec's D01 minimum), but outside the orchestrator's list of five kinds. Noted, not a finding.
  - :420 `[P17 FILL: the Phase 17 logs]`: must not remain (finding 1).
  - :430 university email: describes the human's edit. Filling it would put the email in a third file, while Z3 names the README.
- reports/final-report.md: :3 email, :9 video and :916 final tag are correct. :29 is the FILL legend (finding 6). :33 is the HUMAN B4 legend.
- The release manifest has no markers. `finalTag` is null and listed in fieldsWithoutRecord.

CHECK 5, LINKS
- I checked about 45 relative targets added or relied on by the repair, the fill-ins and B4 (Glob): the phase-17 logs, cleanup and evidence files, billed-totals.md, agent-report-test-engineer-b3t.md, docs/agent-runs/phase-17/final-report.md (its "Factory counts" heading is at :53), the phase-15 p15-w2 plans and records, the runbooks, the phase-16 logs, INPUTS.sha256 and the incident record. All exist.
- The only missing target is docs/agent-runs/phase-17/logs/clean-checkout-check.log (README.md:779, deliverables.md:89, final-report.md:518 and the manifest's finalTest.log.path). That is expected, not a finding.
- Anchors checked:
  - Into the README: #2, #3, #4, #6, #8, #81, #84, #87, #9, #10 and #11.
  - #15-build-deployment-experiment-and-reproduction-automation in the final report.
  - service-limits.md#api-gateway-30-second-integration-timeout-verdict (heading :157) and spark-driver-collects.md#known-limits (heading :257; six limits).
  - evaluation.md: #22, #32, #42, #52, #54, #62, #72, #82, #91, #92, #101, #107, #108, #109, #1011, #9-missing-data and #10-threats-to-validity.
  - architecture.md "Optional components not implemented" (:257).
  - All resolve.

CHECK 6, NEW DEFECTS: findings 1 to 12 above. No contradiction was found between the three documents and the manifest on numbers, dates, IDs or the service count, apart from findings 3, 5, 8 and 9.

WHAT I DID NOT CHECK
- No sha256 was recomputed: prompts, Phase 17 logs, billed-totals.md, dataset-manifest.yaml, evidence manifests, or the manifest's own 9f71aafd….
- I did not run a full link check of the four files; I spot-checked about 45 targets plus the anchors.
- I did not re-read README sections 3 to 7, which the repair did not change, line by line.
- Git history, and the 80 twelve-digit lines of the clean-checkout log (the file is not in the repository).
- Whether the five bucket policies came out identical after the cleanup ("not confirmed" by the records, and stated so).
- The other reviewer's documents and the incident record (outside Part A).
```

## Part B (subagent tokens 354,883; 137 tool uses; 654 s)

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 17 Part B, wave B3-r2: re-review after repair round 1 (decision Z10), Part B of two. Scope: docs/runbook.md, docs/service-limits.md, docs/api.md, docs/demo-script.md, docs/spark-driver-collects.md, docs/evaluation.md, docs/threat-model.md, docs/architecture.md, docs/data-lineage.md, docs/incidents/2026-11-28-f-api-task-stop.md, plus the identity and secrets state of docs/agent-runs/phase-17/ (all files, including logs/ and evidence/). Working tree on HEAD 7fb89aa, uncommitted.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (I have no shell tool). I used Read, Grep and Glob. The guard blocked one Glob (class K3, "File name too long" on a long brace pattern listing 11 phase-15 link targets). I did not retry it in any form.
TEST RESULTS: Reported, not observed. B3-t (agent-report-test-engineer-b3t.md): `sbt -batch clean check` exit 0; 2,775 tests, 0 failed, 0 errors, 8 skipped, 1 ignored; contract tests 50 passed, 1 ignored. The human copied logs/clean-checkout-check.log while this review ran. I read that copy: 5,843 lines; the nine summaries at :1335-2943 sum to 2,775, with 8 skipped (2+6) and 1 ignored; contract tests at :2972 are 50 with 1 ignored; the last line (:5843) is `[success] Total time: 1156 s`. documentation-engineer reported the Phase 16 freeze check `sha256sum -c` rc 0; I did not observe it.
VALIDATION RESULTS: B-2 to B-12 are all RESOLVED; the evidence is in the table below. The fill-ins match their records: billed totals, cleanup counts, clean-checkout counts and dates. About 60 evaluation.md values match the frozen Phase 16 files. Only `[HUMAN B4: demonstration video link]` markers remain (demo-script.md:9, :73, :433). I found 2 new MAJOR findings and 4 NITs. Finding 1 is a partial account number in a new Phase 17 log. Finding 2 is a demo recording status that contradicts the human's P17-H8 statement.
ASSUMPTIONS: The P17-H8 text in orchestrator-notes.md:422-437 is the human's statement as recorded. "[3 digits]" and "[3 digits]" are the first and last three digits of the account number. I infer this from Terraform's 80-character ID shortening: the same SQS URLs, when short enough not to be cut, show `<account-id>` in that position (cleanup-final.log:8086, :8127). Line numbers are as I read the files on 2026-11-29.
RISKS: Finding 1 puts 6 of the 12 account digits into a file about to be committed. The kept reports and logs buckets are named `scholarchain-course-<account>-reports` and `-logs` (cleanup-rehearsal.log:383). That makes the rest recoverable by at most 10^6 bucket-name probes (my inference, not tested). A repository-root search does not see the leak, because .git/info/exclude hides phase-17: a root Grep for `[3 digits]...` returns 0. The orchestrator's scan used a 12-digit pattern and missed it. Finding 2 is known to the orchestrator and is scheduled for an erratum after this review. Until that erratum is applied, demo-script.md misstates when items 9, 12, 13, 19, 20 and 22 were recorded.
MANUAL ACTION REQUIRED: (1) The human, as a disclosed manual edit in their own folder: in docs/agent-runs/phase-17/logs/cleanup-final.log, replace `[3 digits]...[3 digits]` and `[3 digits]...` with `<account-id>` on the 22 lines listed in finding 1, in place, so the line count stays the same. Then update the file's sha256 in reports/releases/release-manifest.json:424 (documentation-engineer, for example in the P17-H8 erratum run). Then rescan this folder for shortened IDs (for example `amazonaws\.com/[0-9]{1,11}\.\.\.` and `:[0-9]{1,11}\.\.\.`), not only for 12-digit words. (2) Apply the planned P17-H8 erratum to demo-script.md (finding 2) and check it.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. The one guard block (K3 on a Glob) affected only an existence check of some Phase 15 link targets; see "Not checked".
NEXT GATE: The human masks the log (finding 1), and documentation-engineer applies the P17-H8 erratum (finding 2) and updates the manifest hash. The orchestrator checks both. Then the human gate.

VERDICT: REQUEST_CHANGES

Both MAJOR findings are cheap pre-commit fixes: a masked log, and an erratum the orchestrator already plans. The repair-round findings B-2 to B-12 are all resolved.

RESOLUTION OF B-2 TO B-12
| # | Status | Evidence (file:line) |
|---|---|---|
| B-2 | RESOLVED | Incident record :141-148 now cites four sections, and each holds the meant text. (1) docs/api.md "## 5. Jobs" (:151); the staleness rule is at :155. (2) docs/runbook.md "## 6. Common failures" (:313); the row "A job reads FAILED with JOB_ABANDONED" is at :339. (3) docs/service-limits.md "## API Gateway 30-second integration timeout: verdict" (:157); P5 is at :195-196 and the staleAfterMs rule at :221-222. (4) docs/api.md "## 4. POST /v1/query" (:82); the kept-key sentence is at :148-149. The record has 254 lines: 250 at Phase 15 (phase-15 agent-report-incident-responder-f-api-incident.md:48), +1 from B0 and +3 from B-2. That fits the recorded diff stat (10 insertions, 6 deletions). I could not observe byte identity of the rest (no git). The orchestrator's diff check is at agent-report-incident-responder-repair-01.md:62-66. |
| B-3 | RESOLVED | service-limits.md :150, :152, :153, :154 and :252, and api.md:71, now cite lines 289, 314, 289, 321, 289 and 314. In runtime_compute/main.tf, the integration is at :289, the `$default` route at :314 and the stage at :321. Also correct: :38 (the env var) and variables.tf :241-251 and :295-298. |
| B-4 | RESOLVED | runbook.md:432-448 covers all 11 classes of the spec's "Cleanup requirements" (spec README:3138-3150): EMR, ECS, networking and load balancers, Neptune, DynamoDB, S3 Vectors, OpenSearch (not implemented), ECR (`force_delete`, ecr/main.tf:21), S3 and retained evidence, Terraform state (bootstrap/main.tf:33), KMS (data_lake/main.tf:67) and Secrets (iam/main.tf:60). The base-stack list at :424-427 matches infra README:87. The instructor-approval condition is at :457-462 (infra README:706). The order is safe: archive (:466), then list-only (:481), then destroy (:498), with no `--delete-evidence-buckets`. will-delete.txt holds no data_lake_evidence address, and cleanup-final.log:8420 keeps it. |
| B-5 | RESOLVED | runbook.md:515 passes `--records-dir EMPTYDIR --plans-dir EMPTYDIR`. Lines :517-520 explain the sweep, which archive-evidence.sh:60-61 and :193-214 confirm. |
| B-6 | RESOLVED | runbook.md:115 has the test block at :1453-3133; the contractTests block at :3135-3162 (nine "No tests to run" lines, then Total 50 with 1 ignored at :3162); and the markTestRun pass at :5158-6050 (marker line :6051). These match both 25-check.log and 25-check.plain.txt, and build.sbt:366-374. |
| B-7 | RESOLVED | runbook.md:69: the first pin was a35a919 (d1-d3-planning.md:30). All 11 manifests now hold ec167a28… at :6, set in 69d41a6 (exp-e2rep-collection.md:187). |
| B-8 | RESOLVED (new NIT 3 on the same line) | runbook.md:133 adds `--neptune-instance-class` and `--emr-core-nodes` (plan.sh:102, :107). Section 9 now has one "Needs" (:429) and one "Order" (:464). |
| B-9 | RESOLVED | (a) :66 cites ExportSpec.scala:181 (`csvRowsPerFile = 0`), and :67 cites :180 (`evidenceShards = 0`). (b) :137-140 add `benchmark.pairsFile`, executor-side only (PathsJob.scala:248-266, :293-296). (c) Known limit 6 (:282-287): there is no autoBroadcastJoinThreshold setting in modules/spark/src/main or scripts/ (Grep), and Fixture.scala:453 sets it to -1. |
| B-10 | RESOLVED | service-limits.md:200 now reads "group median (p50) of 7.97 s" (e-per-mode-group.csv:3, graph T) up to a maximum of 27.05 s (:8, fused G). 7.97 is the lowest group median in the derived tables; D's medians are 17.43 and 18.86 (d-per-level.csv). |
| B-11 | RESOLVED | demo-script.md:56-58: "no gateway cut at 30 seconds occurred", and the anchor resolves to service-limits.md:157. |
| B-12 | RESOLVED | evaluation.md:1224 ("can differ even when the content is otherwise equal (as 8.3 states it)") matches :1019-1021. |
| (B-1, other reviewer's file) | information | No "Known conflict" text remains in README.md, docs/*.md or reports/** (Grep). |

NEW FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input or evidence | Impact | Owning agent | Blocks the gate? | Verification |
|---|---|---|---|---|---|---|---|
| 1 | MAJOR | docs/agent-runs/phase-17/logs/cleanup-final.log, 22 lines: 8083, 8105, 8106, 8107, 8108, 8126, 8129, 8130, 8133, 8134, 8194, 8199, 8208, 8211, 8216-8223 | `module.messaging.aws_sqs_queue_policy.this["embedding-work"]: Still destroying... [id=https://sqs.us-east-1.amazonaws.com/[3 digits]...[3 digits]/scholarchain-course-embedding-work, 00m10s elapsed]`. Terraform's "Still destroying" lines shorten IDs over 80 characters in the middle. The masking function `sc_mask_registry` (scripts/lib/common.sh:121-127) replaces only complete 12-digit runs. So the first three account digits survive on all 22 lines, and the last three on 14 of them. The unshortened graph-load URL is masked correctly (:8086, :8127). | A partial account number goes into a new committed file, against the phase rule "No account ID … in any file" (prompt.md:107; Z3). The kept buckets carry the account in their names, so the remaining digits are guessable (see RISKS). orchestrator-notes.md:365-366 ("the account number appears only masked") is untrue for this file. A root-level scan misses it (.git/info/exclude). | human (docs/agent-runs/** is the human's: mask in place, disclosed); documentation-engineer (the manifest sha256 at release-manifest.json:424); infra-engineer (the masking gap, recorded as a known limit; no script change in Phase 17) | Yes, until masked and rescanned before the commit | Grep `\[id=[^\]]*[0-9]\.\.\.` on the file (22 lines); Read :8078-8137; Read common.sh:121-127; the same pattern finds nothing in phase-14, phase-15 or phase-16 outside a run-ID hash. |
| 2 | MAJOR | docs/demo-script.md:6-8, :42-44, :178, :352-353, :408, :415 (and the item 22 row at :99) | The human's P17-H8 statement (orchestrator-notes.md:422-437) says: items 9, 10, 12, 13, 19, 20 and 21 were recorded on 2026-11-29, with 12, 13 and 19 live against the base stack (runtime and analytics already off); items 11, 14, 15, 18 and the item 22 before-listing on 2026-11-28; and a segment 22b at 20:03 UTC on 2026-11-29 that includes a live read-only post-cleanup check. The script says the LIVE items 12, 13, 19 and 20 were recorded "before the toggles-off of 2026-11-28" (:6-8, :42-44). It says item 9 was "recorded before the toggles-off" (:178) and item 20's "live view before the toggles-off" (:352-353). For item 22 it says "the video shows these records, not a live listing" (:408) and "Live AWS stack: none" (:415), and the :99 row has no 22b. | A grader comparing the video with the script finds dates and stack states that disagree. The provenance of a graded deliverable (D19, Z8) is misstated. P17-H8 lists the same statement in README, deliverables and the final report (Part A reviewer's scope). | documentation-engineer (the planned P17-H8 erratum, orchestrator-notes.md:433-437) | Yes, until the planned erratum is applied and checked | Read demo-script.md in full; Read orchestrator-notes.md:404-444. |
| 3 | NIT | docs/runbook.md:133 | The usage line offers `[--emr-primary-type m5.large\|m5.xlarge]`. envs/course/variables.tf:258 allows only `m5.xlarge`, plan.sh:7 lists only `m5.xlarge`, and runbook :329 says EMR rejects m5.large. The B-8 repair edited this line. | A reader may pass m5.large and get a plan-time validation error (no cost). | documentation-engineer | No | Read plan.sh:1-30; Grep variables.tf. |
| 4 | NIT | docs/demo-script.md:158 | "total time 1156 s, 2026-11-29 19:12:34Z to 19:54:18Z". In the log, 1156 s is only the last sbt command, the markTestRun pass (clean-checkout-check.log:5843). The first pass took 1159 s (:2944), and the wall time was about 42 min (b3t report :12). | A reader may take 1156 s as the run's length. Item 17 (:294) quotes the log line correctly. | documentation-engineer | No | Grep "Total time" in the log. |
| 5 | NIT | docs/evaluation.md:1147 | The A10 bullet cites "Phase 15 gate lines 4 and 60 to 62". The $27.86, the project-only figure and "has not agreed" are at phase-15/human-gate.md:62-66. | Citation precision only. The other cited source, phase-15/final-report.md:92, holds the whole text, so the claim is supported. | documentation-engineer | No | Read human-gate.md:1-90 and final-report.md:86-94. |
| 6 | NIT | docs/threat-model.md:432-434 | "found no EMR, Neptune, ECS, EC2, NAT, load balancer, DynamoDB, ECR, secret or vector resource left". The check counts only *ScholarChain* DynamoDB tables, ECR repositories and secrets (post-cleanup-check.log:10, :12, :13), and the account still holds an unrelated project's tables and ECR repository (orchestrator-notes.md:392-393). runbook.md:546-551 states it correctly. | A slight overstatement of scope. | documentation-engineer | No | Read the log; Grep. |

Observations in the orchestrator's own file (information, not findings): orchestrator-notes.md:389 says the post-cleanup check ran at "19:38 UTC", while the log says 19:40:18Z. The b1-final note at :114-115 already says the log wins. orchestrator-notes.md:438-439 has two stray lines ("Strict basis $51.82 …") inside the P17-H8 section, apparently meant for the bullet at :413.

FINDINGS BY OWNER
- human: 1 (mask the log)
- documentation-engineer: 1 (manifest sha256), 2, 3, 4, 5, 6
- infra-engineer (known limit only, no change in Phase 17): 1 (the shortened-ID masking gap in scripts/lib/common.sh:121-127)

WHAT I CHECKED
- Fill-ins against their records:
  - evaluation.md billed totals (6.2 :667-675, 9.1 :1060, 9.3 :1093-1096, 10.2 :1140-1148) against billed-totals.md: $50.87 broken down by service, $44.30 before tax, tax $6.57; Anthropic $0.95; Voyage $0.00; strict basis $51.82 with A10 NOT MET; project-only about $19.85, with no claim that the instructor agreed (:1146); credits $49.43 and $1.44 out of pocket; the lag and December caveats.
  - Spot-check against the frozen Phase 16 files, all equal. 15 EMR values (emr-runs.csv). 9 cost values (cost-per-run.csv). The D table, about 30 values (d-per-level.csv). F-api 34.033 and 36.232 (f-recovery.csv). Answers 0.940 (0.921-0.957), 0.901 (upper 0.945), low 0.653 and 0.896 (4-answers/summary.json).
- Runbook "observed" text against the logs:
  - Rehearsal: inventory 189 (:213); 150 DELETE and 13 KEEP (:378-379; the raw counts of 151 and 15 include total and notice lines); PRECHECK 0/16/0 (:1036, :1054); destroy plan 0/0/150 (:7671); RESULT (:7687).
  - Final: "11 changed" (:1102), with 11 "Modifications complete" lines and none for the 5 bucket policies, stated as observed; 150 destroyed (:8240); inventory after 39 (:8418); RESULT (:8421).
  - Lists: line counts 189/39/150/13. The 39 are the 13 kept resources plus 26 data sources.
  - Post-cleanup check at 19:40:18Z.
  - Archive: RunLedger 113 and EvidenceBundle 787 (Count lines, no NextToken). The three leftover records are from 2026-11-23 at e7930203.
- Demo items 7, 17 and 22 against the clean-checkout log, the b3t report and the cleanup files. Cleanup dates in scope are 2026-11-29; the only 2026-11-30 mention is runbook :418, which states the earlier plan.
- B-9 against the Spark code and tests. The 30-second citations against the Terraform.
- The runbook's per-class table against will-delete.txt: 5 tables, 3 ECR repositories, 2 secrets, 4 queues, the vector bucket and 5 indexes, the VPC, the budget, CloudTrail, Step Functions; no EMR, ECS or Neptune.
- Markers: no `[P17 FILL` anywhere in scope, and none in the incident record.
- Identity and secrets in docs/agent-runs/phase-17/ (searched explicitly, including logs/, evidence/ and the new clean-checkout log):
  - Emails: only the explained strings at review-report.md:241.
  - 12-digit numbers: only 000000000000 (b2.md:90, 11-help-emulator-check.log:5 and :29, orchestrator-notes.md:328) and the explained values at review-report.md:238-242.
  - Key prefixes appear only as bare names or masked; there is no prefix-plus-value string. No `pa-`, `ghp_`, `github_pat_`, `xox`, Bearer, private key or SigV4 example secret.
  - A scan for 40-character base64 strings finds only git SHAs, DBLP keys and temp paths.
  - No ARN with an account number, no execute-api, Neptune or ECR registry host, and no caller ARN in evidence/. IP addresses are only AWS prefix-list ranges and private VPC ranges.
  - Exception: finding 1.
- `/home/` count (the accepted class, not flagged): 74 lines in 17 files.
  - Real paths: 8 agent reports (a1 7, b1-fill 3, b1-final 11, b1a 2, b1b 3, b2 3, b4 3, repair-01 9); 5 replay logs (16-package 7, 21-service-start 1, 25-check 8, 25-check.plain 8, summary.txt 1); review-report.md:255 (1).
  - Textual mentions only: orchestrator-notes 5, final-report.md 1, b3t 1.
  - clean-checkout-check.log: 0.
- Links: the clean-checkout log now exists, so links to it resolve (threat-model.md:6, demo-script.md:157 and :293). I confirmed every phase-17 log and evidence target and the phase-14 targets I listed.

NOT CHECKED
- Byte identity of the incident record outside the cited lines (no git diff); I relied on the line count and the orchestrator's recorded diff.
- sha256 values: the clean-checkout log, the SHA256SUMS freeze, the manifest (no shell).
- Existence of some phase-15 link targets: runbook-window1 and window2, the w1-preflight-1 report, phase-15 orchestrator-notes, the exp-d collection report, the w2-smoke-after-start report and block-a/07-sbt-check.log. The guard blocked that Glob (K3). I rely on the reported link checks (B4: 1,385 links, 0 broken apart from the then-pending clean-checkout log).
- README.md, docs/deliverables.md, reports/final-report.md and the release manifest (the Part A reviewer's scope), except the manifest hash line that finding 1 touches.
- The demonstration video, the PNG plots, and the provider consoles behind the billed totals.
- Every number in architecture.md, data-lineage.md and threat-model.md (sampled only).
```

## Combined verdict (orchestrator)
**REQUEST_CHANGES.** Part A: 1 MAJOR (two `[P17 FILL` markers left), 4 MINOR, 7 NIT. Part B: 2 MAJOR (a partial
account number on 22 lines of `logs/cleanup-final.log`; the demonstration recording status, P17-H8), 4 NIT. Every
prior finding is resolved (Part A 1 to 18 and B-1: 16 resolved, 2 partly; B-2 to B-12: all resolved). Z10 allows one
repair round, which is spent; the three MAJOR items block the commit and go to the human for a decision (the Phase 16
H-21 precedent: an authorized erratum at the gate).
