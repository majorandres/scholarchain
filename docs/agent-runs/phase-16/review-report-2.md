# Phase 16, wave 4 — code-reviewer re-review (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: phase-16 Wave 4 re-review (decision Y11), saved as docs/agent-runs/phase-16/review-report-2.md. A read-only adversarial review of the repaired docs/evaluation.md against review-report.md (parts A and B), the human's decisions H-18, H-19 and H-20, and the frozen raw outputs. HEAD 062bc7b; the Phase 16 work is untracked.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: reported, not observed.
- documentation-engineer (agent-report-documentation-engineer-w4.md): link check of 196 links, 0 bad; `sha256sum -c --quiet SHA256SUMS` rc=0 after its edits.
- Orchestrator check in the same file: `sha256sum -c` passes; docs/evaluation.md has 1,266 lines.
- I ran neither. By Grep count, SHA256SUMS has 88 lines and INPUTS.sha256 has 1,814, which agrees.
VALIDATION RESULTS:
- I read docs/evaluation.md in full (1,267 lines), both parts of review-report.md, the H-18 to H-20 entries (orchestrator-notes.md:218-241) and the repair report.
- I checked every number and file:line citation the repair added against its source (list at the end). All hold except the items under "New findings".
- H-18 scope: 4-answers/summary.json has exactly 13 intervals whose method is "Wilson score, claims treated as independent":
  - aws: identifier, contradiction, coauthor edge, graph path, publication;
  - live: numerical, contradiction, coauthor edge, graph path;
  - replay: contradiction, coauthor edge, whole-path form, publication.
  These 13 are the ones the document marks "not reliable", with counts. No other claim-level Wilson interval appears in the document. Bootstrap and question-level intervals are kept. The group 1 Wilson intervals and the per-repeat n=8 retrieval intervals are kept, as H-18 allows. The pooled n=16 found-target interval is removed. The "mean" rows show only the two repeat values.
- Security scan of docs/evaluation.md: no 12-digit number, email address, AKIA/ASIA key, ARN or private key, and no /home/ or /mnt/ path. The one regex hit is "sk-" inside "task-stop". The 10-digit numbers at line 901 are byte sizes.
ASSUMPTIONS:
- Severity follows the reading recorded in review-report.md part A (MAJOR = misstates what a group measured; MINOR = a wrong or misleading statement with limited effect; NIT = cosmetic or precision).
- I treat H-18's scope as the orchestrator recorded it (orchestrator-notes.md:227-232).
- Numbers the repair did not touch were verified in Wave 3. I did not re-verify them.
RISKS:
- N-1 below is a factual error in the negative-results list, which a gate reader will see first.
- The guard-block list (19 lines) is "at least". I did not search for further missed lines.
MANUAL ACTION REQUIRED: the human decides whether N-1, a one-line wording fix, is applied at save time or carried as a Phase 17 erratum. The work order allows one repair round only.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Phase 16 human gate. Nothing below blocks it. N-1 (MINOR) and the NITs can be carried to Phase 17 for documentation-engineer, together with the 10.11 known defects for experiment-engineer.

VERDICT: APPROVE

No BLOCKER or MAJOR remains. Every finding from both review parts is resolved in the form the human chose. One new MINOR and several NITs, all in docs/evaluation.md, are listed below.

RESOLUTION TABLE (document lines refer to docs/evaluation.md as read now)

| Finding | Status | Evidence |
|---|---|---|
| A-F1 | resolved | 4.1:286-292 and 10.5:1147-1151 state that fused equals vector-only by construction (Runtime.scala:115-117 and :305-308, re-read). 4.3:333-335 rewritten; the "data cannot say" sentence is gone (Grep). 5.3:484-486 added (see N-5). |
| A-F2 | resolved | 10.1:1093-1097: the 48 linked bundles out of E's 96 cite 2966a78f (g3 summary.json:973, :991-992); the 7 window-1 answers cite 29e274d2; the AWS set pools two graph runs. 5.2:443 says the same (see N-9). |
| A-F3 | resolved (known defect) | 10.11:1231 is accurate; the effect is stated (5.2:443, 10.1). |
| A-F4 | resolved (H-18) | 5.1:373-379; 13 counts marked "not reliable" in 5.2 (393, 396-398, 418, 420-422, 435-436, 438-440); 10.9:1194-1202; 10.11:1232. Each matches the summary.json method strings. |
| A-F5 | resolved (H-18) | 4.1:284-285; 4.2:304, 307 and 319; 10.9:1203-1205; 10.11:1233. g3 summary.json:181 shows n=16; found-target-rate.csv shows 16/16. |
| A-F6 | resolved | 5.1:358-361; 5.2:415 and 442. aws-answers.csv:87 (E vector, INSUFFICIENT_EVIDENCE, 1 claim). summary.json: aws 246 answers with claims against 245 that did not abstain; live 12 against 11. |
| A-F7 | resolved | 2.2:130 and 133-137; scope-table.csv:6 (6,433/3,567, zero-filled 0.000 to 0.150). The conditioning matches g1_stats.py:55-106. |
| A-F8 | resolved | 5.1:363-369; 5.2:396. |
| A-N1 | resolved (known defect) | 10.11:1235 |
| A-N2 | resolved | 5.5:531-532 |
| A-N3 | resolved | 4.3:336-338 |
| A-N4 | resolved | 5.2:466-469 (no interval; "variability between two draws") |
| A-N5 | resolved | 3.1:191-193 |
| A-N6 | resolved | 2.2:158 ("label `local`") |
| A-O1 | no change needed (H-20) | 10.11:1251 records it. |
| A-O2 | resolved | 10.8:1181-1183 |
| B-1 | resolved | 7.2:819-830 ("script-rule bounds", "definite" gone); 9.1:1032; 7.3:836-837. Citations verified: incident-responder-n1-citations.md lines 1 and 32-33; evidence-1.csv:214-221 (ap7-prep BLOCKED-ON, run3/4/6 FAILED). |
| B-2 | resolved (H-18) | 7.1:714-716; 7.2:732 and 738-766; 7.3:840; 9.1:1033; 10.11:1236. All 19 cited lines exist, each records a guard block, and none contains "BLOCKED by". None is among the 4 Phase 15 rows of evidence-7.csv. See N-2. |
| B-3 | resolved | 6.1:566-567; 6.2:641 and 663-680; 6.3:696-698. Cost-log lines 26, 26-27, 57, 58-59, 89, 90 and 104-106 verified. See N-6a and N-8. |
| B-4 | resolved | 6.2:589-591 (268 = 8+60+200; caps 20/60/200 at summary.json:665, :945, :1243); 10.11:1237 |
| B-5 | resolved (known defect) | 7.2:829-830; 9.1:1032; 10.11:1238 |
| B-6 | resolved | 6.1:542-549 (matches the `variability` note at summary.json:1907, the recon.* ids at :1799-1892, and `d.api_cpu_max_percent` at :444); 9.1:1030; 10.11:1239 |
| B-7 | resolved | 6.1:554-556; 6.2:573 and 583-585 (c50: 188×429 + 10×202 = 198; the raw note is quoted correctly) |
| B-8 | resolved, but N-1 introduced | 6.2:628-631 equals `f.load_requests` (202: 52, 500: 8) and `f.replays` (51/1/8); 1.5:84-86; 6.3:694 |
| B-9 | resolved (H-19) | 7.1:718-720; 7.2:796-813; 10.10:1211-1219. Every REQUEST_CHANGES line verified: phase-14 k22:41 and k31-k32:29; phase-15 review-report:30, experiments:31, experiments-r2:27/94/155, w1k1:23, embed-cap:16, d3:21. The re-reviews APPROVE. The repair-named reports equal evidence-5.csv:62-64, :119-122 and :124-130. Human values equal human-factory-counts.csv and plot-repair-rounds.csv. See N-4. |
| B-10 | resolved | 8.3:989-998; 10.8:1185-1186. Both 06 files read: 16 byte differences; object counts equal for 14 of them; graph/export (1044 / 1200245351) and graph/neptune (260 / 498646460) identical; j01 20 objects, 37356616 vs 37359081. See N-7 and the NOTE. |
| B-11 | resolved | 9.1:1028-1029 (phase-15 human-gate.md:41-42 verified) and :1034 (evidence-3.csv has 51 ownership-phrase rows); 9.3:1067-1070; 10.11:1240 |
| B-12 | resolved (known defect) | 10.11:1241 |
| B-13 | resolved (known defect) | 10.11:1242 (validation log :54 and :60, `inputs.py check` 0 differences) |
| B-14 to B-17 | resolved (known defects) | 10.11:1243-1246 |
| B-18 | resolved | 10.2:1118 (phase-15 human-gate.md:87 is "dead-letter behaviour not shown") |
| B-19 | resolved | 8.2:932-935; INPUTS.sha256 lines 510 = 527 (f79ce7eb…) and 531 = 714 (3b39f6f9…); deploy-checks.csv has 6 Phase 15 rows |
| B-20 | resolved | 7.2:736; 10.11:1247 (phase-01/human-gate.md:168 is evidence-6.csv:8) |
| B-21 | resolved | 8.3:986; 10.8:1181-1183 |

NEW FINDINGS (ranked)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N-1 | MINOR | docs/evaluation.md:84-85 (1.5) | "of the 60 replays 1 ended '202 FAILED' and 8 stayed '202 QUEUED'" | "stayed" is false. The raw note `f.replays` (5-performance/summary.json:1686) records only the replay's HTTP response ("202 QUEUED n/a": 8). The Phase 15 record says the 8 replay-created jobs, for the 8 requests refused with 500, "all SUCCEEDED at stage audit, error null, all VERIFIED" (agent-report-experiment-engineer-exp-f-api-collection.md:111 and :131). A completed recovery is listed as a negative result, against the document's own 6.2:630-631 ("returned"). No number changes. Suggested fix: say "8 returned '202 QUEUED' as new jobs, which later SUCCEEDED (Phase 15 record)", or keep only the 8 HTTP 500 and the 1 FAILED. | documentation-engineer | Read both lines and summary.json:1640-1693; Grep on the frozen 5-performance folder: no final state is recorded for the 8 jobs. |
| N-2 | NIT | docs/evaluation.md:739-763 | (a) The method sentence says the 19 lines were found by grepping "guard blocked" and "blocked by the guard". At least 7 cited lines contain neither phrase: w2e1:29 "Guard blocks", w2e3-d-questions:13, l13-summary:39 "Guard block:", exp-b4:147 and exp-b2:45 "One guard block", incident-responder-w2-smoke-after-start:14 "Three guard blocks", service-engineer-f-api-stop-look:11. (b) The per-line counts are inconsistent. w2e1:29 is marked "(two)" but lists three blocks: W4, X1 awk, X1 python heredoc. d1-d2-prep:37, l13-summary:39, exp-b2:45 and exp-c:78 each record two blocks and carry no count. | The list cannot be reproduced from the stated method. No total is claimed, so no reported value changes. | documentation-engineer | All 19 lines read. |
| N-3 | NIT | docs/evaluation.md:1030-1031 (9.1) | The "Source" column says "same" for the Variability and Billed cost total rows. | The two inserted rows (1028-1029, "Phase 15 record") broke the "same" chain. Those two rows now point to the Phase 15 record instead of the group 5 summary (`variability` at summary.json:1902, `cost.billed_total` at :396). | documentation-engineer | Read 1023-1032. |
| N-4 | NIT | docs/evaluation.md:808 (7.2 H-19 table, phase 05 row) | "not tabulated here" | evidence-4-reports.csv:15 records phase-05/review-report.md:16 "VERDICT: REQUEST_CHANGES", and :14 records review-report-repair-01.md:27 APPROVE. The in-wave listing for one of the three human-supplied values is incomplete, though disclosed. | documentation-engineer | Grep of the phase-05 review reports and the CSV. |
| N-5 | NIT | docs/evaluation.md:484-486 (5.3) | "So fusion's effect on the answers comes from the graph facts the fused mode adds." | A causal claim inferred from the code. The text itself says the raw answer files do not test it, but it lacks the HYPOTHESIS or "unverified" label the document requires (line 9). | documentation-engineer | Read. |
| N-6 | NIT | docs/evaluation.md:668-674 (cost-log table), :804-808 (in-wave cycles table) | Two new tables without their own A11 label | Y10 (prompt.md:117) asks for a label "in every table". This is the same class as A-N6. The section labels at 650 and 725 cover them only implicitly. | documentation-engineer | Read. |
| N-7 | NIT | docs/evaluation.md:990-997 (8.3) | New on-disk facts: 14 of 16 object counts equal; the Neptune export prefixes identical | Measured facts appear only in an Interpretation subsection (and in 10.8). 8.2 lists only the differing leaves. Moving them to 8.2 would keep Measured apart from Interpretation. | documentation-engineer | Read. |
| N-8 | NIT | docs/evaluation.md:79-91 (1.5) | The list omits the B-4core cost overrun. | 6.2:677-678 says the overrun is "kept as a negative result", but the 1.5 list, which the spec gate points to, does not include it. | documentation-engineer | Read. |
| N-9 | NIT | docs/evaluation.md:443 | "The E bundles cite the 50k run (…, `g3.run_record`)" | The cited source covers only the 48 linked T bundles ("Graph run(s) in the 48 linked bundles", g3 summary.json:973), not all 96 E bundles. 10.1:1093 states this precisely. | documentation-engineer | Read. |
| NOTE | NOTE | docs/evaluation.md:989-997, 1185-1186 | The 8.3 reasoning addresses only the part-file guess. | Equal object counts with different byte sizes do not by themselves show that record content differs. For example, if the records carry the run ID (CLAUDE.md provenance rule) and the files are compressed, the run ID alone changes the size. I did not verify compression or record fields. The text already says record equality is shown only for the unit files. No change requested. | documentation-engineer | Read; an alternative explanation, not verified. |

FINDINGS BY OWNER
- documentation-engineer: N-1 to N-9, NOTE
- experiment-engineer: none new (the 10.11 defects stay carried to Phase 17 under H-18)

GATE-BLOCKING ITEMS: none. N-1 is the only factual error, in the negative-results summary; it is a one-line fix. The human may apply it at save time or carry it, with N-2 to N-9, to Phase 17.

NUMBERS AND CITATIONS CHECKED (all equal unless a finding is named)
- 06 S3 sizes (both 06-s3-prefix-sizes.txt files, replay-differences.csv:91-108):
  - 18 of 40 leaves; 22 equal;
  - 16 byte differences = 15 prefixes + graph total;
  - objects 3787/3803 and 659/675;
  - object counts equal for the other 14 (262, 261, 452, 521, 105, 217, 20, 5, 5, 24, 11, 7, 28, 9);
  - graph/export and graph/neptune identical;
  - j01 37356616/37359081;
  - all 16 table rows.
- D: 268 = 8+60+200; caps 20/60/200; 42 admitted = 8+3+21+10; c50 188×429 + 10×202 = 198, 2×000; 0 answers/s; raw note "42 of 280"; c10 2xx 24.
- F-api: 52×202 and 8×500; replays 51/1/8; 4 in flight (3 SUCCEEDED, 1 abandoned); 844 polls = 174+670; 15 gateway 5xx (14×500, 1×503) (see N-1).
- LLM F1: 0.048780 [0.042553, 0.162162]; 6,433 defined, 3,567 undefined; zero-filled 0.000 to 0.150 (scope-table.csv:6, summary.json:996-1016).
- Cost log: lines 26 (0.43), 26-27 (about 0.80, $0.49 "pipeline's 41 min"), 57 (about 0.86, manifest 0.83), 58-59 (about 1.44, manifest 1.12, "about +$0.3"), 89 ($0.1159), 90 ($0.3225), 104-106 ($0.3254, manifest $0.30, about $0.65). EMR note "pipeline window only; excludes EBS, NAT…" (summary.json:1333).
- Guard blocks: 35 block-message rows in evidence-3.csv, 35 rows in evidence-7.csv, 51 ownership-phrase rows in evidence-3.csv; all 19 cited lines (see N-2).
- In-wave cycles: 8 Phase 15 and 2 Phase 14 REQUEST_CHANGES verdict lines; the re-review APPROVE lines; 4 + 7 + 3 repair-named reports; cross-check values 05 3/2/3, 14 0/0/4, 15 1/1/7, phase 07 1/4/8.
- First pass: 76/44/32 (unchanged); n1-citations.md:1 and :32-33; evidence-1.csv:214-221.
- Deploy records: INPUTS.sha256 510 = 527 and 531 = 714; 6 records, 4 distinct (deploy-checks.csv).
- Known-defects table: each row checked against the review findings and code names (interval_for at g4_answers.py:451, wilson at g4_util.py:83); validation log :54 and :60.
- Other citations: Runtime.scala:115-117 and :305-308; phase-15 human-gate.md:41-42 and :87; phase-01 human-gate.md:168; phase-05 human-gate.md:95; g3 summary.json:181 (n=16) and :973/:991; aws-answers.csv:87; aws 271/26/246, live 20/9/12; SHA256SUMS 88 lines; INPUTS.sha256 1,814 lines.
- Links: every new link target exists (19 Phase 15 reports, both 06 files, cost-log.md, human-factory-counts.csv, review-report.md, incident record, validation log, all frozen CSV, JSON and PNG files), and the new in-page anchors (#1011-…, #108-…, #72-measured, #41-method, #93-other-missing-data) match their headings.

NOT CHECKED
- File hashes (no shell); the PNG plots; the full 196-link check (only the new or changed links).
- Numbers the repair did not change (verified in Wave 3, not redone).
- Whether more Phase 15 or earlier guard-block lines were missed beyond the 19.
- Whether the 48 G bundles of E cite the 50k run (N-9).
- Compression and record fields of the B outputs (NOTE).
- Phase 15 final-report.md lines cited in 10.2 (unchanged since Wave 3).
- Unrelated: the aws-api MCP server shows an upstream deprecation notice; docs/agents.md already records this as known limit V-H15.

Relevant paths:
- /home/majorandres/scholarchain/docs/evaluation.md
- /home/majorandres/scholarchain/experiments/results/phase-16/5-performance/summary.json
- /home/majorandres/scholarchain/docs/agent-runs/phase-15/agent-report-experiment-engineer-exp-f-api-collection.md
- /home/majorandres/scholarchain/experiments/results/phase-16/6-factory/evidence-4-reports.csv
- /home/majorandres/scholarchain/docs/agent-runs/phase-16/review-report.md

---
Orchestrator check (2026-11-29): N-1 confirmed. `agent-report-experiment-engineer-exp-f-api-collection.md:111`
reads "The 8 replay-created jobs ... all SUCCEEDED at stage audit, error null, all VERIFIED". `docs/evaluation.md:84-85`
says the 8 "stayed '202 QUEUED'". The orchestrator cannot edit `docs/evaluation.md` (documentation-engineer's file).
The fix is left to the human at the gate: a one-line erratum now, or carried to Phase 17.
