STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: phase-16 Wave 4, one repair round of docs/evaluation.md, applying H-18, H-19, H-20 and the findings of review-report.md (parts A and B).
FILES CREATED: none
FILES MODIFIED:
- docs/evaluation.md (the only file I wrote)
COMMANDS RUN: read-only greps and reads of the review, the Phase 15 reports, `cost-log.md` and the frozen results; Python helper scripts in /tmp/claude-1001/p16-w4/ and /tmp/claude-1001/p16-w2/ (checks, link check, number check, output scan); `sha256sum -c --quiet SHA256SUMS` in the results folder (rc=0 after my edits); `git status --short`. No sbt, AWS or git write.
TEST RESULTS:
- Link check: 196 links. 171 file links, including 6 PNGs, all resolve. 25 in-page anchors all resolve. 0 bad.
- Number check: 30 checks of numbers or file:line citations I added or changed, each against its file. 28 matched on the first run. The 2 FAILs were a wording mismatch in my search string (the j01 prefix values were correct) and a cost-log line I had wrong (see RISKS 1). I fixed the second and the text now matches. The checks covered:
  - the 06 S3 sizes: 16 byte differences, object counts equal for 14 of them, 3,787 against 3,803 and 659 against 675, j01 20 objects with 37,356,616 against 37,359,081 bytes, Neptune export prefixes identical;
  - D: 268 requests, c50 188 refusals plus 10 202s, 0 answers per s;
  - F-api: 52 202s and 8 500s, replays 51/1/8;
  - the LLM F1 zero-filled 0.000 to 0.150, 6,433 and 3,567 replicates;
  - cost-log lines 26, 57, 58 to 59, 89, 90, 104 and 106;
  - 51 ownership-phrase candidates, 35 rows in `evidence-7.csv`;
  - Phase 15 gate lines 41 to 42 and 87;
  - `INPUTS.sha256` lines 510/527 and 531/714 equal in pairs;
  - all 19 listed guard-block lines exist and none contains "BLOCKED by";
  - the repair-named and review file names exist.
- I also verified F1 and N3 against `ranked-results.csv`: the fused and vector key lists are identical in all 16 pairs, and in all 32 bundles ranks 1 to 5 are researcher profiles and ranks 6 to 10 are paper abstracts. For F6, aws-answers.csv has exactly 1 abstaining answer with a claim.
VALIDATION RESULTS:
- Output scan: 12-digit numbers 0, emails 0 (the only `@` is "recall@K"), `/home/` 0, `/tmp/` 0, AKIA 0, `sk-` 0, the two key-variable names 0.
- Frozen results intact: `sha256sum -c --quiet SHA256SUMS` rc=0 after my edits. git status shows only docs/evaluation.md new from me.
ASSUMPTIONS:
- H-18(a) scope, found by scanning every interval in `4-answers/summary.json`: only intervals whose method is "claims treated as independent" at 0 % or 100 %. That is aws identifier, contradiction, coauthor edge, graph path and publication; replay contradiction, coauthor edge, whole-path form and publication; local-live numerical, contradiction, coauthor edge and graph path. All now show the plain count and "interval not reliable". Question-level Wilson intervals (planner, abstention precision and recall) and bootstrap intervals are kept.
- H-18(b): the found-target interval and the "n=16" mean rows are no longer given as intervals. Per-repeat n=8 intervals stay. No replacement interval was computed.
RISKS:
1. The orchestrator's and reviewer's reading of cost-log line 105/106 ("$0.3225 to D") conflicts with cost-log lines 89 to 90. Those lines give D = $0.1159 and $0.3225 as the window-2 total after D. I cited it that way and made no claim of a discrepancy.
2. The "at least these 19 lines" list (the guard blocks the "BLOCKED by" rule missed) is my own grep and hand-read of `docs/agent-runs/phase-15/*.md`. It is not a recount, and no total is added to the 35. Line 18 of the w1-runtime report was left out as a duplicate of line 19.
3. The in-wave review table for H-19 lists file:line of REQUEST_CHANGES verdicts and repair-named reports from `evidence-4-reports.csv` and `evidence-5.csv`. The phase 05 row lists repair-named reports only. The Phase 15 REQUEST_CHANGES reviews other than the results-summary one are described as in-wave cycles each followed by an APPROVE line or re-review file in the CSV. I did not read each report to confirm the later verdicts beyond the CSV text.
4. The document is long (about 1,300 lines). The 10.11 defects table lists the review ids as the human directed. Items B-14 to B-17 are listed with the effect "none".
5. Guard blocks: none this round.
MANUAL ACTION REQUIRED:
- The human still adds the billed totals at the gate (H-5). The placeholder lines are in 6.2 and 9.1, and no billed number is in the document.
- Wave 4 re-review goes to review-report-2.md.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of docs/evaluation.md (review-report-2.md).

Finding table. Findings that were not changed are marked; all line numbers are in docs/evaluation.md.

| Finding id | Result | Document line(s) |
|---|---|---|
| A-F1 (fused equals vector-only by construction) | fixed: stated in 4.1, rewritten in 4.3, added to 10.5 and 5.3; the "data cannot say" sentence removed | 286-292, 336, 1118 area (10.5), 5.3 |
| A-F2 (single served graph run) | fixed: E bundles cite the 50k run; the 7 window-1 answers cite the 10k run; the answers do not record the run | 1093, 443 |
| A-F3 (no graph-run field) | stated as a known defect, not fixed (Y9) | 443, 10.11 (1221) |
| A-F4 (claim Wilson at 0 % and 100 %) | fixed in text: 13 intervals marked "not reliable", plain counts, rule described in 5.1 and 10.9 | 374-378, 5.2 tables, 1194 |
| A-F5 (n=16 intervals) | fixed in text: found-target and mean rows marked not reliable (repeats not independent), no replacement | 276-280, 304, 307, 319 |
| A-F6 (abstaining answers carry claims) | fixed: 1 AWS and 1 local-live | 5.1, 5.2 tables |
| A-F7 (LLM-path F1 interval) | fixed: zero-filled 0.000 to 0.150 shown, and what the primary interval conditions on | 133 and the table row |
| A-F8 (coauthor-edge rule differs by set) | fixed: replay is a proxy on a subset, "lower bound" called a misnomer | 364 |
| A-N1 (doubled pointer in g1 notes) | stated as a known defect, not fixed | 10.11 |
| A-N2 (clarity 2 to 4) | fixed | 531 |
| A-N3 (rank overstatement) | fixed: ranks 1 to 5 profiles, 6 to 10 abstracts | 336 |
| A-N4 (repeat agreement interval) | fixed: Wilson removed, "variability not an interval" | 5.2 repeat paragraph |
| A-N5 (1,046 files include shards) | fixed | 192 |
| A-N6 (population table label) | fixed: label `local` added | 1 |
| A-O1 (labeller's name) | not changed (H-20) | not applicable |
| A-O2 (10.8 object counts) | fixed | 10.8 |
| B-1 (first-pass bounds) | fixed: "definite" removed, script-rule bounds, examples, 9.1 row corrected | 819, 9.1 (1028 area) |
| B-2 (guard blocks) | fixed: 35 shown as a lower bound, 19 file:line citations, no recount; the rule listed as a defect | 736, 740, 10.11 |
| B-3 (cost-log figures) | fixed: cost-log lines 26 to 27, 57, 58 to 59, 104 to 105, "pipeline window only" caveat, B-4core overrun | 676 and the cost tables in 6.2, 6.3 |
| B-4 (268, not 280) | fixed, with the note's defect listed | 6.2 after the D table, 10.11 |
| B-5 (hardcoded notes) | stated as a known defect; the text notes the contradiction with phase 14 = 0 | 819, 10.11 |
| B-6 (a, b, c) | fixed in 6.1: no "one successful C run", `recon.*` is a subset, pipeline seconds from `pipeline-record.json` | 545 |
| B-7 ("completed") | fixed: defined in 6.1, caveat under the D table, column headers | 554 |
| B-8 (F-api errors and 1.5) | fixed: 8 of 60 HTTP 500 and replay outcome; added to 1.5 with the 50k size differences | 628, 1.5 |
| B-9 (repair-round basis) | fixed per H-19: basis stated, in-wave cycles table with files, 10.10 | 796 |
| B-10 (part-file guess) | fixed: 14 of 16 object counts equal, Neptune export identical, still labelled unverified (H-15) | 991, 10.8 |
| B-11 (worker F, 4-repeat E, ownership violations) | fixed in 9.1 and 9.3; no count-3 row stated | 1028, 1034 |
| B-12, B-13 (freeze guard, deleted input) | listed as known defects, not fixed | 10.11 |
| B-14 to B-17 | listed as known defects, no value changes | 10.11 |
| B-18 (gate line 62 to 87) | fixed | 1118 area |
| B-19 (4 distinct deploy records) | fixed | 927 |
| B-20 (doc part and defect) | fixed: the 18 manual changes marked approximate; defect listed | 736, 10.11 |
| B-21 ("graph total") | fixed in 8.3 and 10.8 | 8.3, 10.8 |
| Section 1.4 | fixed: the review has happened (REQUEST_CHANGES), this is the repair round, re-review goes to review-report-2.md | 75 |
| H-18 known-defects subsection | added as 10.11 "Known defects in the frozen raw outputs (not fixed, Y9)" | 1221 |

Link check: 196 links, 0 broken, 0 bad anchors.

File for the human: /home/majorandres/scholarchain/docs/evaluation.md

---
Orchestrator check (2026-11-29):
- `sha256sum -c --quiet SHA256SUMS` in `experiments/results/phase-16/` passes after the repair, so the freeze is
  intact. `git status --short` shows only `docs/evaluation.md`, `experiments/evaluation/` and
  `experiments/results/phase-16/` untracked, as before.
- `docs/evaluation.md`: 1,266 lines. "not reliable" appears 16 times. "definite" no longer appears. The 35 guard-block
  lines are called a lower bound (lines 732, 738 and 1033). Line 173 keeps the group 1 Wilson lower bound for 40 of 40
  and line 332 keeps the per-repeat n=8 bound, both outside the H-18 scope as recorded.
- RISKS 1: the orchestrator made no claim about cost-log lines 105 and 106. Review part B finding 3 cites lines
  104-105 for the F-api model spend. The agent's reading of lines 89 and 90 stands for the re-review.
