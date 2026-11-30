# Review report 3, Phase 17 Part B (B3-r3, the final reviewer's check after the P17-H9 erratum)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed.

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 17 Part B, the final reviewer's check after the human-authorized erratum (P17-H9). Read-only and targeted. Scope: the erratum's changes for the 18 findings of review-report-2.md (Part A 1 to 12, Part B 1 to 6) and for P17-H8, in README.md, docs/deliverables.md, docs/demo-script.md, docs/runbook.md, docs/evaluation.md, docs/threat-model.md, reports/final-report.md and reports/releases/release-manifest.json; the masked docs/agent-runs/phase-17/logs/cleanup-final.log; and the markers that remain. Archived by the orchestrator as review-report-3.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (I have no shell tool). I used only Read, Grep and Glob. There were no guard blocks.
TEST RESULTS: Reported, not observed. From agent-report-test-engineer-b3t.md: `sbt -batch clean check` of the git archive of 7fb89aa ran 2026-11-29 from 19:12:34Z to 19:54:18Z and exited 0. Totals: 2,775 tests, 2,767 passed, 0 failed, 0 errors, 8 skipped, 1 ignored. Contract tests: 50 passed, 1 ignored. From the erratum author's report: `python3 -I -m json.tool` on the manifest returned rc 0; the Phase 16 `sha256sum -c` returned rc 0; the link check counted 1,411 links with 0 broken; the sha256 values were recomputed. I observed none of these. I recomputed no hash.
VALIDATION RESULTS: All 18 findings and P17-H8 are RESOLVED (table below). I found 6 new findings: 1 MINOR and 5 NIT. None is CRITICAL or MAJOR, and none blocks the gate. The masked log is clean on every required pattern. There is no `[P17 FILL` string in README.md, docs/ outside docs/agent-runs/, or reports/. Every remaining `[HUMAN B4: …]` marker names a real human step.
ASSUMPTIONS: The P17-H8 text at orchestrator-notes.md:425-440 is the human's statement as given. The 22-line set and the 22/14 split come from review-report-2.md Part B finding 1. The sha256 values are taken as reported, because I cannot hash. Line numbers are as I read the files on 2026-11-29. The Phase 11 severity scale applies.
RISKS: The manifest still lists two apply outcomes as having no record, although archived stdout logs state PASS for both (new finding 1). It under-reports and invents nothing. The new hash of the masked log (ebd9824b…96fa) and the clean-checkout log hash are recorded but not recomputed by me. The 22b segment at 20:03 UTC and the recording dates rest only on the human's statement. No recording is in the repository.
MANUAL ACTION REQUIRED: The human's existing `[HUMAN B4` edits (list below). Optionally route new findings 1 to 6 (all non-blocking) to documentation-engineer; whether to fix them before the gate is the human's decision.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The orchestrator's pre-commit scan, then the human's B4 edits, then the Phase 17 human gate and commit.

VERDICT: APPROVE

No critical or major verified finding remains. The three MAJOR items of review-report-2.md are resolved: the two `[P17 FILL` markers, the partial account number in cleanup-final.log, and the P17-H8 recording status.

RESOLUTION TABLE (review-report-2.md findings and P17-H8)

| Finding | Status | Evidence (file:line) |
|---|---|---|
| P17-H8 (demo recording status) | RESOLVED | Every place matches the human's statement exactly: items 11, 14, 15, 18 and the item 22 before-listing on 2026-11-28 on the full stack; items 9, 10, 12, 13, 19, 20 and 21 on 2026-11-29 before the final cleanup; 12, 13 and 19 live against the base stack (tables, vectors and dashboard still existed; runtime and analytics already off); 22b at 20:03 UTC on 2026-11-29 after the cleanup (RESULT: PASS line, inventory counts 189 and 39, a live read-only post-cleanup check, all 0 except the 3 kept buckets). Places: README.md:23; docs/deliverables.md:329-336 (D19); reports/final-report.md:40-46; demo-script.md:6-16, :52-54, :96-109, :419-422, :429-430, :434-437. Grep for "before the toggles-off" and "LIVE segments before" in README.md, deliverables.md, demo-script.md and final-report.md returns 0 hits. No document still says all items were recorded before the toggles-off. See new finding 4 for one wording in item 20. |
| A1 (two `[P17 FILL` markers) | RESOLVED | README.md:143 now gives the clean-checkout facts and a pointer to row L3. deliverables.md:423 (Phase 17 D03 row) is filled; I checked it against a Glob of docs/agent-runs/phase-17/ and its logs/ and evidence/ folders. The gate cell keeps a `[HUMAN B4` marker. `[P17 FILL` count: 0 in README.md, 0 in docs/ outside agent-runs/, 0 in reports/. |
| A2 (manifest fields that have records) | RESOLVED as scoped (same-class residual: new finding 1) | (i) applyOutcome for n=1 and 3 to 11 equals Plans table rows 1 and 3 to 11 of reports/deployments/2026-11-23-course.md:38-48; n=14 equals row 15 (:52); the "11 more plans" count is right. (ii) loader:1 to loader:6 are at p14-k30-runtime-on-13.txt:343, p14-toggles-off-14.txt:1243, p14-k33-runtime-on-16.txt:318, p14-toggles-off-17.txt:1243, p15-w1-toggles-off.txt:1243 and p15-w2-toggles-off.txt:1243. (iii) Plan 15's api:3 and worker-service:3 are at p14-k33-runtime-on-16.txt:268 and :279. The digest stays null, and I found no digest for tag 0c8921f83930 in phase-14/**. (iv) The five schema IDs equal the `title` values: answer.v1 :2, answer.v2 :2, evidence-bundle.v1 :4, query-plan.v1 :2, semantic-context.v1 :4. Assets.scala:72-79 is the title check. See new finding 2. |
| A3 (passed-count label) | RESOLVED | release-manifest.json:21-22 and :29-30 give testsTotalOnePass 2775 and testsPassedOnePass 2767. My sum of b3t.md:23-31 is 2,767 passed and 2,775 total; skipped 8 (2+6), ignored 1. Same figures in README.md:143 and :781 and in final-report.md:521. |
| A4 (AuthHealthSpec:518) | RESOLVED | README.md:766 lists it with diff-services.patch:5048, by file and line only. final-report.md:564-567 now says the README names "every place that the two reviews found, not more than that". I did not re-read the fake value (see "not checked"). |
| A5 (L7 second pass) | RESOLVED | README.md:785: the second pass is `markTestRun`, and `contractTests` is a separate 50-test `testOnly`. |
| A6 (stale legend) | RESOLVED | final-report.md:29-34 and deliverables.md:14-19 no longer contain the string `[P17 FILL`. |
| A7 (L20 present tense) | RESOLVED | README.md:798 now says the targets exist. |
| A8 (README.md:23 overstatement) | RESOLVED | See the P17-H8 row. |
| A9 (who wrote the name) | RESOLVED | deliverables.md:432-434 says documentation-engineer wrote the name on the human's instruction (P17-H3). This agrees with final-report.md:677. |
| A10 (Count lines) | RESOLVED | README.md:627, deliverables.md:345 and final-report.md:879 cite RunLedger.json:7583 and EvidenceBundle.json:16467. Grep confirms `"Count": 113` and `"Count": 787` there, and no NextToken in either file. |
| A11 (images.note inference) | RESOLVED | release-manifest.json:53 now excludes plan 15. Deployment report :22 and :24 state the identical digest for all three repositories. |
| A12 (B4 checklist) | RESOLVED | final-report.md:677 lists the clean-checkout log copy and the masking as done. release-manifest.json:40-46 gives the log path (the file exists), inRepository true, sha256 cbd3920c…34da4 and 5843 lines. |
| B1 (partial account digits) | RESOLVED | See check 3 below. |
| B2 (demo status) | RESOLVED | See the P17-H8 row. |
| B3 (runbook m5.large) | RESOLVED | runbook.md:133 now reads `--emr-primary-type m5.xlarge`. |
| B4 (1156 s) | RESOLVED | demo-script.md:168 gives the wall time 19:12:34Z to 19:54:18Z (about 42 min) and says 1156 s is only the final `markTestRun` pass. |
| B5 (evaluation citation) | RESOLVED | evaluation.md:1147 now cites lines 4 and 62 to 66. I checked phase-15/human-gate.md:4 (NOT MET) and :62-66 ($27.86, project-only, "has not agreed"). |
| B6 (threat-model scope) | RESOLVED | threat-model.md:433 now says "ScholarChain" DynamoDB tables, ECR repositories and secrets, and notes the unrelated project. This matches post-cleanup-check.log:10, :12 and :13. |

CHECK 2, RELEASE MANIFEST
- applyOutcome: the 11 filled values match the Plans table (rows above).
- loader and plan 15 revisions: all 8 cited plan-text lines checked (above).
- Schema IDs: all five titles checked (above).
- Test counts: total 2,775, passed 2,767, skipped 8, ignored 1 match b3t.md:23-41. perTaskTotals are in first-pass order.
- finalTest.log: the file is in the repository. Its sha256 is recorded as reported.
- Masked log entry: release-manifest.json:446 records sha256 ebd9824bef39f7a07695c11fe496e9cac2d221e3f3d195cb41c22c94f76496fa, with a redaction note (P17-H9, 22 lines, line count 8421 unchanged, old hash superseded).
- phase17Logs: 47 entries, equal to the 47 files a Glob finds under logs/.
- Remaining 7 fieldsWithoutRecord entries: items 1, 2, 5, 6 and 7 really have no record. Item 3 discloses that two digests come from the report and not from a deploy record. Item 4 is contradicted by archived records (new finding 1).
- Nothing filled by inference: I found no invented value. The schema "enforced" citation is new finding 2.
- No release-manifest@1 schema file exists, so the new keys break nothing.

CHECK 3, MASKED LOG (docs/agent-runs/phase-17/logs/cleanup-final.log)
- Pattern `id=[^\]]*[0-9]\.\.\.`: 0 hits.
- `amazonaws\.com/[0-9]`: 0. `amazonaws\.com/[^<]`: 0.
- `[0-9]\.\.\.`: 0. `\.\.\.[0-9]`: 0. `(course|tfstate)-[0-9]` in logs/: 0.
- The only runs of 12 or more digits are inside alphanumeric hex IDs: sgr-031b…, lines 505, 1355, 6892, 6895, 6900, 8032; and a 64-hex id, lines 1600 to 1966. sc_mask_registry (common.sh:126) excludes these by design, and they are not account-shaped.
- All 22 listed lines (8083, 8105-8108, 8126, 8129, 8130, 8133, 8134, 8194, 8199, 8208, 8211, 8216-8223) show `<account-id>`. There are 22 `<account-id>...` fragments: 14 `<account-id>.../` and 8 `<account-id>...scholarchain`.
- The last line is 8421 (RESULT: PASS). A Grep for empty lines confirms there is no line 8422, so the file has 8,421 lines.
- cleanup-rehearsal.log also has 0 hits for the shortened-ID patterns.

CHECK 4, MARKERS
- `[P17 FILL`: 0 hits in README.md, docs/ outside agent-runs/, and reports/ including the manifest.
- `[HUMAN B4: …]` markers, each a real human step:
  - README.md: :3 email; :22, :580, :838, :851 video; :27, :845 repository URL; :28, :241, :846 final tag; :825 repository URL and final tag; :91 Phase 17 accepted commit.
  - docs/deliverables.md: :35 repository URL; :36 final tag; :37 instructor access; :77 and :423 Phase 17 gate and accepted commit; :329 video; :434 university email (it describes that the email stays a marker; Z3 names the README); :18 is the legend.
  - docs/demo-script.md: :19, :83, :449 video.
  - reports/final-report.md: :3 email; :9 video; :923 final tag; :33 is the legend.
- The two legend lines contain the literal `[HUMAN B4: ...]`, so a grep check after B4 will still hit them. They are expected text, not a finding.

CHECK 5, MASKING-GAP KNOWN LIMIT
- README.md:669 (section 9, "Phase 17") and final-report.md:825 state the sc_mask_registry gap: owner infra-engineer, no script change in Phase 17. Neither quotes a digit.
- final-report.md:677 discloses the human's redaction as a manual edit (P17-H9).
- No 12-digit run, `amazonaws.com/` followed by a digit, account ARN, `NNN...` fragment, email address, key prefix or `/home/` path appears in any of the 8 changed files.

NEW FINDINGS (ranked)

| # | Severity | File:line | Failing input or evidence | Impact | Owning agent | Blocks gate? | Verification |
|---|---|---|---|---|---|---|---|
| 1 | MINOR | reports/releases/release-manifest.json:546 (fieldsWithoutRecord item 4), :226 and :229 (applyOutcome null); reports/final-report.md:929 | The manifest says no record states the apply result of n=20 `p15-w1-analytics-on-2` or n=23 `p15-w2-b2-on`. But docs/agent-runs/phase-15/evidence/p15-w1-records/experiments/deploy-stdout-p15-w1-analytics-on-2.log:48 ("Apply complete! Resources: 1 added") and :190-191 ("result=PASS lastStep=done"; "RESULT: PASS deployed fbe11ac9839e with the approved plan p15-w1-analytics-on-2") record it. So do .../p15-w2-records/experiments/deploy-stdout-p15-w2-b2-on.log:64 (5 added) and :206-207 (RESULT: PASS … p15-w2-b2-on). The manifest already uses this kind of file as a source (n=21, :110). The parenthetical at :546 ("other plans' results are filled from reports/deployments/…") is also inexact: n=18, 21, 22 and 24 to 26 come from Phase 15 records. | Two Z9 fields are left empty and declared recordless although records exist. This is the residual of A2(i). Nothing is invented. | documentation-engineer | No | Grep RESULT/lastStep in both logs; Read the end of each log; Read phase-15/human-approvals.md W1-P2 and W2-P1 |
| 2 | NIT | release-manifest.json:369 and :373 | answer@1 and semantic-context@1 cite "Assets.scala:72-79 reads and enforces". But Assets.allFiles (:51-52) loads only query-plan.v1, answer.v2 and evidence-bundle.v1 (:46-48). A Grep of modules/**/main finds answer.v1.schema nowhere and semantic-context.v1.schema only in a comment (SemanticContext.scala:89). The ID values themselves are correct (from `title`). | The source overstates enforcement for 2 of the 5 schemas. The wording came from review-report-2 A2(iv). | documentation-engineer | No | Read Assets.scala:41-85; Grep |
| 3 | NIT | README.md:669; reports/final-report.md:825 | Both say "the first and last three digits … stayed on 22 lines". The last three survived on 14 of the 22 lines. The masked file shows 14 `<account-id>.../` and 8 `<account-id>...scholarchain` fragments, which agrees with review-report-2 Part B finding 1. No digit is quoted. | A wrong count in a known-limit statement. | documentation-engineer | No | Grep counts 14 and 8 |
| 4 | NIT | docs/demo-script.md:363-364 | Item 20: "Recorded: yes (the live view on 2026-11-29 before the final cleanup, P17-H8; …)". P17-H8 (orchestrator-notes.md:427-429) names only items 12, 13 and 19 as recorded live. For item 20 it says only "recorded on 2026-11-29, before the final cleanup". README.md:23, deliverables.md:332-334 and final-report.md:42-44 do not claim a live view for 20. demo-script.md:434-437 leaves item 20's live view in neither group. | Attributes to the human's statement more than it says. | documentation-engineer | No | Read demo-script.md in full; Read orchestrator-notes.md:425-440 |
| 5 | NIT | docs/deliverables.md:423 (counting rule :400-401) | The Phase 17 row says "13 (`agent-report*.md` …)". The folder now holds 14 such files: agent-report-documentation-engineer-erratum.md was saved after the run. The row counts that report only under "Repair records". | A count that is stale once the report is saved. | documentation-engineer | No | Glob docs/agent-runs/phase-17/* |
| 6 | NIT | reports/final-report.md:568-570 (inside the erratum's edited range :560-568) | It says "The account-number exposures that did happen were in session transcripts only". The same report at :677 and :825 discloses a partial account number on 22 lines of a repository working-tree file, masked before the commit. The "committed evidence" half of the sentence still holds. | An internal contradiction in the security section. | documentation-engineer | No | Read final-report.md:555-570, :677, :825 |

Information, not findings: README.md:798 says every expected-later target exists "except review-report-3.md, human-gate.md and commit.txt", but those three are not among the 67 linked targets (harmless wording). orchestrator-notes.md:367 has the same "first and last three digits" wording as finding 3 (a human-owned file, outside scope).

FINDINGS BY OWNER
documentation-engineer: 1, 2, 3, 4, 5, 6 (all non-blocking)
human: the B4 markers only.

WHAT I CHECKED
- All 18 findings and P17-H8 in the 8 scoped files, at the cited lines.
- The deployment report Plans table.
- The 8 plan-text lines and the 5 schema titles, and Assets.scala:41-85.
- The b3t counts, by my own arithmetic.
- phase-15/human-gate.md:1-6 and :58-69.
- The DynamoDB Count lines.
- post-cleanup-check.log.
- The full masked log scan, and common.sh:121-139.
- The phase-17 folder listings (Glob).
- The marker sweep, and the identity and key scan of the 8 changed files.

NOT CHECKED
- Any sha256: the masked log, the clean-checkout log, the manifest's own hash, the prompts, and the Phase 16 freeze. I have no shell.
- Byte identity of the unchanged text (no git diff); I reviewed only the changed lines and their context.
- The full 1,411-link check (reported). I spot-checked the new link targets and the `#9-known-limits` anchor.
- The fake value at AuthHealthSpec.scala:518 (not re-read, so it is not quoted).
- The orchestrator's docs/agent-runs/phase-17/final-report.md (outside scope; at a glance its :30-31 reflects P17-H8).
- The video, and the 22b segment itself.
- reports/deployments/2026-11-23-course.md beyond the Plans table and lines 18-26. It is unchanged in Phase 17, and its `NNN...` matches are hex hash abbreviations.
```
