# Agent report: documentation-engineer, the P17-H9 erratum (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
210,768; 115 tool uses; 313 s. Authorized by the human (P17-H9), outside the repair-round count (the Phase 16 H-21
precedent).

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B erratum (P17-H8, P17-H9), fixing every finding of docs/agent-runs/phase-17/review-report-2.md (Part A 1 to 12, Part B 1 to 6). The scope also includes the manifest's clean-checkout log hash and the hash of the masked cleanup-final.log.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/README.md
- /home/majorandres/scholarchain/docs/deliverables.md
- /home/majorandres/scholarchain/docs/demo-script.md
- /home/majorandres/scholarchain/docs/runbook.md
- /home/majorandres/scholarchain/docs/evaluation.md
- /home/majorandres/scholarchain/docs/threat-model.md
- /home/majorandres/scholarchain/reports/final-report.md
- /home/majorandres/scholarchain/reports/releases/release-manifest.json
OUTPUTS: /tmp/claude-1001/p17/link-check-4.log, and /tmp/claude-1001/p17/expected.txt (the 87 unique expected-later targets)
COMMANDS RUN: read-only grep, ls, sed -n, wc, sha256sum, `python3 -I -m json.tool`, the link checker (as a file), `sha256sum -c --quiet SHA256SUMS` in experiments/results/phase-16, and one `while read` loop of `[ -e ]` tests. No sbt, no AWS call, no helper script. No guard block occurred.
TEST RESULTS: not applicable (documentation only; no sbt run).
VALIDATION RESULTS:
- Manifest: `python3 -I -m json.tool` rc=0.
- Phase 16 freeze (I edited docs/evaluation.md): `sha256sum -c --quiet SHA256SUMS` rc=0.
- Link check: 1,411 links, 1,272 resolved, 0 broken, 139 expected later.
- Expected-later targets: every one of the 87 unique targets exists (`[ -e ]` from the linking file's own folder), 0 missing.
- Not linked anywhere (only named in text, so not in the checker's counts): docs/agent-runs/phase-17/review-report-3.md, human-gate.md and commit.txt. `ls` confirms all three are absent, as expected.
- `[P17 FILL` count in README.md, docs/*.md, reports/ (including the manifest): 0.
ASSUMPTIONS:
- The report's plan-table row numbers differ from the manifest's `n`, so I mapped them by plan name and sha256.
- Plan n=10 (analytics-on-9): the report says only "the human applied it (cluster created 16:19:25.7Z), did not re-read the deploy record". The manifest says exactly that, with no PASS or FAIL.
- Loader revisions use the same "state before the next plan" method as the existing api and worker-service revisions: loader:1 (deploy 1) to loader:6 (deploy 6). I verified each cited plan-text line.
- The orchestrator-notes P17-H8 text is the only record of the demo recording status. The video link stays a marker.
RISKS: The manifest's `generatedUtc` still shows the first version's time; a new `erratum` field says so. Item n=20 and n=23 applyOutcome stay null (no record read). Plan 15's digest stays null. The demo statement for item 22b is the human's, not verifiable in the repository. I did not recompute the other 45 Phase 17 log hashes in the manifest; I recomputed only the two changed ones.
MANUAL ACTION REQUIRED: the human's existing `[HUMAN B4` edits (the markers listed below). The orchestrator should run its identity scan again (no digit of the account number is written anywhere by me; no email address added).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer's check of the erratum (review-report-3.md), the orchestrator's pre-commit scan, then the human's B4 edits and the Phase 17 gate.

FINDING MAP (finding → fixed where)
| Finding | Fixed where |
|---|---|
| P17-H8 / Part B 2 / Part A 8 | docs/demo-script.md: "Recording status" lines 6-19 (with 22b); rule 2 near :52; item table :96-109 (9, 10, 11, 12, 13, 14, 15, 18, 19, 20, 21, 22 with 22b); items 9 (:188), 11 (:222), 12, 13, 19, 20, 22 (22b, and its Live line); the Gaps section. README.md:23. docs/deliverables.md D19 (:330-338). reports/final-report.md:40-46. All cite orchestrator-notes "P17-H8". |
| Part A 1 (a) | README.md:143: the marker is replaced by the clean-checkout facts and a pointer to row L3 |
| Part A 1 (b) | docs/deliverables.md:423 (the Phase 17 row of the D03 table), filled from `ls`: 13 reports, review-report-a, review-report, review-report-2 and review-report-3 (to come), the b3t report, 3 repair records, folder files, logs, and evidence/p17-final. The "gate and commit" cell is kept as the human's marker. |
| Part A 2 (i) applyOutcome | manifest: n=1, 3 to 11 and 14 (with `applyOutcomeSource`) |
| Part A 2 (ii) loader revisions | manifest: `loaderTaskDefinitionRevision` loader:1 to loader:6 on each deploy, with the cited plan-text lines |
| Part A 2 (iii) plan 15 | manifest: api:3 and worker-service:3 from p14-k33-runtime-on-16.txt:268 and :279; the digest stays null |
| Part A 2 (iv) schemas | manifest: `prompts.versionIds` has five new entries (answer@1, answer@2, evidence-bundle@1, query-plan@1, semantic-context@1) from each `title` and Assets.scala:72-79 |
| Part A 2, the final report's list | reports/final-report.md "Release manifest (Z9)", list items 1-7 (rewritten) plus a paragraph on what was filled |
| Part A 3 | manifest `finalTest`: `testsTotalOnePass` 2775, `testsPassedOnePass` 2767, plus a note on the 448 of 450 and 457 of 463 lines. README.md L3 row (:782). final-report.md:521 (the clean-check paragraph). |
| Part A 4 | README.md:766 (the new list item for the AuthHealthSpec.scala:518 value and diff-services.patch:5048, by file and line only). final-report.md:560-568 (the completeness claim). |
| Part A 5 | README.md row L7 (:786): the second pass is `markTestRun`; the `contractTests` block is a separate 50-test `testOnly` |
| Part A 6 | reports/final-report.md:29-33 (the legend) and docs/deliverables.md:15-17 (the legend); no `[P17 FILL` string remains |
| Part A 7 | README.md L20 row (:798): every expected-later target exists except the three later files |
| Part A 9 | docs/deliverables.md:432-434 (the name was written by documentation-engineer on the human's instruction, P17-H3) |
| Part A 10 | links to RunLedger.json (Count line 7583) and EvidenceBundle.json (Count line 16467), "truncated=false is the human's account", no `NextToken`: README.md:627, docs/deliverables.md:345, reports/final-report.md:877 |
| Part A 11 | manifest `images.note` (plan 15's digest has no record) |
| Part A 12 | reports/final-report.md:680-681: the clean-log copy and the masking are listed as done |
| Part B 1 (known limit) | README.md section 9, "Phase 17" list (the `sc_mask_registry` bullet, owner infra-engineer, no digit quoted). final-report.md limitations paragraph in section 23 and the manual-edits record (:680-681) |
| Part B 3 | docs/runbook.md:133 (`--emr-primary-type m5.xlarge`) |
| Part B 4 | docs/demo-script.md item 7 (:167): 19:12:34Z to 19:54:18Z, about 42 min, and 1156 s is only the last markTestRun pass |
| Part B 5 | docs/evaluation.md:1147 (phase-15/human-gate.md lines 4 and 62 to 66) |
| Part B 6 | docs/threat-model.md:432-436 (ScholarChain tables, repositories and secrets, and the kept buckets; the unrelated project is outside this state) |
| Item 9 (the clean-checkout log hash) | manifest `finalTest.log`: `sha256` cbd3920c3809bbb9916bb2ecfddf69e1356c42f6903b74a711a6e197e0c34da4 (recomputed with sha256sum, equal to the expected value; `inRepository` true; the "copy pending" gap removed from `fieldsWithoutRecord` and the final report). The file is added to `evidence.phase17Logs`. |

ITEM 11 (masked log's hash): done. `grep -c -E 'id=[^]]*[0-9]\.\.\.' docs/agent-runs/phase-17/logs/cleanup-final.log` printed 0, so I computed `sha256sum`: ebd9824bef39f7a07695c11fe496e9cac2d221e3f3d195cb41c22c94f76496fa (8,421 lines; the file now has `<account-id>` where the partial digits were). The manifest's `phase17Logs` entry for cleanup-final.log carries it, with a note that the human redacted the file (P17-H9), and the old hash is superseded.

MANIFEST
- sha256 of reports/releases/release-manifest.json after the erratum: b8cfc45afe60db3ca0b01ae127c5363f834a88ef5cc5bca230a16439503269fa
- `fieldsWithoutRecord` (7 entries):
  1. codeCommit.finalTag
  2. images.deployed[p14-k31-runtime-on-15].digest
  3. images.deployed[89712b4e3e39, 11ecc73fab98].digest
  4. terraformPlans.approved[n=20 p15-w1-analytics-on-2, n=23 p15-w2-b2-on].applyOutcome
  5. terraformPlans.finalCleanup.*.sha256
  6. models.llm.temperature
  7. datasets: snapshot ID of OpenAlex, Crossref and ORCID

REMAINING `[HUMAN B4` MARKERS (file:line)
- README.md: 3, 22, 27, 28, 91, 241, 580, 825, 838, 845, 846, 851
- reports/final-report.md: 3, 9, 33, 923
- docs/deliverables.md: 18, 35, 36, 37, 77, 329, 423, 434
- docs/demo-script.md: 19, 83, 449 (the video link)

`[P17 FILL` count: 0.

Replayed commands
- `grep -c -E 'id=[^]]*[0-9]\.\.\.' .../cleanup-final.log` → 0.
- `sha256sum clean-checkout-check.log cleanup-final.log` → cbd3920c...34da4 and ebd9824b...496fa (full values above).
- `python3 -I -m json.tool reports/releases/release-manifest.json` → rc 0 (twice, the last after all edits).
- `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS` → rc 0.
- The link checker (command as given) → "done [1411, 1272, 0, 139]".
- `ls` of review-report-3.md, human-gate.md and commit.txt → missing, as expected.
- `[ -e ]` test of the 87 unique expected-later targets from each linking file's folder → 0 missing.

Not replayed: the AWS commands and the demonstration recording (not in the repository). The human's statement P17-H8 is cited as the source.

Link check: /tmp/claude-1001/p17/link-check-4.log. Totals: 1,411 links, 1,272 resolved, 0 broken, 139 expected later (87 unique). By file (resolved/expected-later): README 109/60, deliverables 246/21, demo-script 85/15, runbook 69/18, threat-model 122/7, architecture 60/4, final-report 210/14, and 0 broken everywhere.
```

---
Orchestrator check (2026-11-29): manifest `python3 -I -m json.tool` OK, sha256 `b8cfc45afe60db3c…`; 0 `[P17 FILL`
in README.md, docs/** (outside docs/agent-runs/) and reports/**; identity scan of the 14 deliverable files (the 13
documents and the manifest): 0 twelve-digit words, 0 email addresses, 0 key prefixes with values, 0 `/home/` paths,
0 ARNs with an account number, 0 `amazonaws.com/` followed by a digit; the two `NNN...` hits in
docs/data-lineage.md:272 and :343 are abbreviated hashes of evidence and run IDs, not account digits.
