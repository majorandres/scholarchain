# Agent report: documentation-engineer, the P17-H10 erratum (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29. Only the harness's two-space indent was removed, and the human's
email address, which the report quoted twice (VALIDATION RESULTS, email scan), is replaced by `[the human's university
email address]` (a disclosed redaction). Subagent tokens 82,754; 34 tool uses; 96 s. Authorized by the human
(P17-H10), outside the repair-round count (the Phase 16 H-21 precedent).

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, erratum P17-H10 (text only), in docs/demo-script.md, reports/final-report.md and docs/deliverables.md.
FILES CREATED: none in the repository. Outside the repository: /tmp/claude-1001/p17/lc2.py (read-only link checker) and the before-copies in /tmp/claude-1001/p17/erratum-2-before/ (demo-script.md, final-report.md, deliverables.md), copied before the first edit.
FILES MODIFIED: /home/majorandres/scholarchain/docs/demo-script.md, /home/majorandres/scholarchain/reports/final-report.md, /home/majorandres/scholarchain/docs/deliverables.md
COMMANDS RUN: mkdir and cp of the three originals; grep -n -i "live" over the three files (the Grep tool was not available, so I used bash grep); read-only sed -n; ls of the files I link to; python3 -I /tmp/claude-1001/p17/lc2.py (link check); grep for 12-digit words and email addresses; diff against the before-copies.
  - One Bash call was blocked by the guard (class X1, a loop with `$f` as an argument in a compound command). I did not work around it. I reran the same checks as separate plain commands.
TEST RESULTS: none run (no sbt, as ordered).
VALIDATION RESULTS:
- Link check: 607 relative links across the 3 files, 0 broken. The checker also checks .md anchors. I did not check the line numbers in the anchors I did not touch.
- 12-digit scan: no hits.
- Email scan: two hits, both already in the files and not added by me: [the human's university email address] in docs/deliverables.md:436 and reports/final-report.md:3. I added no email address and no key.
- `grep -n -i "live"`: every remaining hit in demo-script.md is one of the following.
  - A genuinely live item: 11, 14, 15, 18, the item 22 before-listing, segment 22b, or the Block C description (items 11, 14, 15, 18).
  - A plan instruction or label: "Show (LIVE)" for items 11, 12, 13, 14, 15, 16, 19 and 20, and "Live AWS stack: yes/no".
  - A new P17-H10 sentence that says 9, 10, 12, 13, 19 and 20 were not live.
  - Items 12 and 13 still have a "Show (LIVE)" instruction, which I kept as a plan. In the item 12 "Show" line, the sentence on archived files (no stack needed) is unchanged.
  - In final-report.md and deliverables.md the only hits are the corrected sentence and unrelated mentions: the Phase 15 live smoke of item 14, "live APIs", and "found live".
  - final-report.md:677 mentions "the correction of the demonstration recording status (P17-H8, applied in the erratum run)". It is a process record, not a live claim, so I left it.
- README.md, docs/evaluation.md and reports/releases/release-manifest.json: I did not edit them. I did not grep them myself; I relied on your note that they carry no such claim.
ASSUMPTIONS:
- Item 9: "an archived `emr-steps.csv`" is named without a link, as ordered.
- Item 13: `bundle-parsed-8.json` is named as the human's file, not in the repository, and not linked. I link nothing in its place. The repository folder holding `bundle-parsed-A.json` and `bundle-parsed-B.json` is mentioned in demo-script.md only as a fact.
- Items 10 and 20: the label column keeps the plan wording, with "(the plan)" added. The status says "not a live recording (P17-H10)". I did not state what the video shows.
- For items 9, 12, 13 and 19, the label column now says "ARCHIVED (as recorded; planned LIVE ...)", following the human's statement that the video labels them ARCHIVED.
- I added an "Item 9" bullet, "Recorded (P17-H10)", before the "Show" bullet, because item 9 had no separate "Recorded" line.
- I kept P17-H8 where it still correctly cites the human's statement (the status heading, the item 11 line, the 22b lines).
RISKS: The demo script's item 12, 13 and 19 sections still describe a LIVE show-instruction as a plan, with the correction next to them. Check the wording against your own reading.
MANUAL ACTION REQUIRED: Record the erratum in the gate and in disposition NIT 4, as the P17-H10 text says. I may not write under docs/agent-runs/**.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The orchestrator diffs the three files against /tmp/claude-1001/p17/erratum-2-before/ and re-scans. Then the human's Phase 17 gate.

Replayed commands: the link-check script (607 links, 0 broken) and the scans above. Not replayed: no operational command was documented or replayed.
Link check: 607 relative links, 0 broken, in the three files.

Changed lines (new line numbers are in the new file):

| file:line (old to new) | Old text (short) | New text (short) |
|---|---|---|
| docs/demo-script.md:10-12 to 10-27 | "Items 12, 13 and 19 were recorded live against the base stack ..." | A P17-H10 correction: 9, 12, 13 and 19 were recorded on 2026-11-29, 03:53 to 04:05 UTC, from archived files, not live; the files are named. 10 and 20 were not live either. A new bullet gives the live set: 11, 14, 15, 18, the 22 before-listing, 22b. |
| demo-script.md:52-54 to 67-69 | "they were recorded on 2026-11-28 ... and 2026-11-29 (before the final cleanup) ... followed" | The live ones were recorded on 2026-11-28 and as 22b; the 2026-11-29 recordings before the cleanup were not live (P17-H10). |
| demo-script.md:75 to 90 (block B) | "LIVE for the EMR console view; ARCHIVED for local counters" | Appended "(the plan; the recording of 9 was ARCHIVED and of 10 not live, P17-H10)". |
| demo-script.md:76 to 91 (block C) | "LIVE (16 can be LOCAL)" | Appended "(the plan; the recordings of 12 and 13 were ARCHIVED, P17-H10)". |
| demo-script.md:78 to 93 (block E) | "19, 20: LIVE ..." | Appended "(the plan; the recording of 19 was ARCHIVED and of 20 not live, P17-H10)". |
| demo-script.md:96 to 111 (item 9) | "LIVE and ARCHIVED / yes (2026-11-29, before the final cleanup)" | Label "ARCHIVED (as recorded; planned LIVE and ARCHIVED)". Status: from an archived `emr-steps.csv` and the Hadoop README job graph (P17-H10). |
| demo-script.md:97 to 112 (item 10) | "yes (2026-11-29, before the final cleanup)" | Added "not a live recording, P17-H10". The label is unchanged apart from "(the plan)". |
| demo-script.md:99 to 114 (item 12) | "LIVE, or archived export / yes (2026-11-29, live against the base stack)" | Label ARCHIVED. Status: from archived RunLedger.json and EvidenceBundle.json, not a live AWS read (P17-H10). |
| demo-script.md:100 to 115 (item 13) | "LIVE / yes (... live against the base stack)" | Label ARCHIVED. Status: from the human's saved bundle `bundle-parsed-8.json`, not in the repository, not a live read (P17-H10). |
| demo-script.md:106 to 121 (item 19) | "LIVE / yes (... live against the base stack)" | Label ARCHIVED. Status: from the dashboard definition in main.tf and archived metrics.json, not a live read (P17-H10). |
| demo-script.md:107 to 122 (item 20) | "yes (2026-11-29, before the final cleanup)" | Added "not a live recording, P17-H10". |
| demo-script.md:188 to 203-205 (item 9) | "Show (LIVE, recorded on 2026-11-29 ... (P17-H8), or the archived records now)" | New "Recorded (P17-H10)" bullet, then "Show (LIVE as a plan, and the archived records now)". |
| demo-script.md:205 to 222 (item 10) | "Show (LIVE, recorded)" | "Show (LIVE as a plan; the 2026-11-29 recording was not live, P17-H10)". |
| demo-script.md:209 to 226-227 (item 10) | "Recorded: yes." | "Recorded: yes, on 2026-11-29 before the final cleanup; not a live recording (P17-H10)." |
| demo-script.md:238-239 to 256-258 (item 12) | "Recorded: yes, on 2026-11-29 live against the base stack ... (P17-H8)" | "from archived files, not a live AWS read (P17-H10)", with links to RunLedger.json and EvidenceBundle.json. |
| demo-script.md:251 to 270-273 (item 13) | "live against the base stack (the vectors still existed; P17-H8)" | From the saved bundle `bundle-parsed-8.json` in the human's folder, not in the repository, not a live read (P17-H10). The repository holds -A and -B instead. |
| demo-script.md:335-336 to 357-358 (item 19) | "the recording is the observation of what the dashboard showed" | "the recording of 2026-11-29 ran on the dashboard definition and archived metrics.json, not on the live dashboard (P17-H10)". |
| demo-script.md:338 to 360-362 (item 19) | "live against the base stack (the dashboard still existed; P17-H8)" | From main.tf and metrics.json, not a live AWS read (P17-H10). |
| demo-script.md:363-364 to 387-388 (item 20) | "Recorded: yes (the live view on 2026-11-29 ..., P17-H8; ...)" | "Recorded: yes, on 2026-11-29 before the final cleanup; not a live recording (P17-H10)." |
| demo-script.md:434-437 to 458-463 (Gaps) | "Items 11, 13, 14, 15, 18 and 19 ... (items 12, 13, 19, which were recorded live ...)" | The live recordings are only 11, 14, 15, 18, the 22 before-listing and 22b. 9, 12, 13 and 19 were recorded from archived files, and 10 and 20 were not live (P17-H10). |
| reports/final-report.md:43-44 to 43-46 | "with 12, 13 and 19 live against the base stack (the tables, the vectors and the dashboard still existed ...)" | A P17-H10 correction with the archived files named, `bundle-parsed-8.json` as the human's file not in the repository, 10 and 20 not live, and the live set. |
| docs/deliverables.md:333-334 to 333-336 (D19) | The same sentence | The same replacement, citing section "P17-H10" of phase-17/orchestrator-notes.md. |
```

---
Orchestrator check (2026-11-29):
- The three before-copies in `/tmp/claude-1001/p17/erratum-2-before/` have the sha256 the orchestrator recorded
  before routing (`84451a52…53`, `8a4da096…37`, `2b428d4b…1b`), so they are the true originals.
- `diff` against them: changes only in the regions of the table above (demo-script 16 hunks, final report 1,
  deliverables 1). Nothing else in the three files changed.
- `README.md`, `docs/evaluation.md` and `reports/releases/release-manifest.json` are unchanged (same sha256 as
  before routing), so the Phase 16 freeze is not touched.
- Scan of the three changed files: no 12-digit word, no key, no ARN with an account number, no `amazonaws.com/`
  followed by a digit, no shortened ID, no `/home/` path. Email: only the human's own address at
  reports/final-report.md:3 and docs/deliverables.md:436 (the human's B4 edits; the second moved from :434 by the
  erratum's two added lines).
- New sha256: docs/demo-script.md `c8fd1e28f52ad961…5e3d`, reports/final-report.md `60530e476f5dbf91…796e`,
  docs/deliverables.md `7340ac4b66042cef…8b4a`.
- No code-reviewer check of this erratum was run; the human's P17-H10 order did not include one.

## Follow-up: README.md:23 (same run, resumed by the orchestrator's message)
The orchestrator's re-scan found the same claim in README.md:23, which the work order had wrongly called free of it
(an orchestrator error: the grep matched the line, but only its first 160 characters were read). The agent's second
report, saved verbatim (indent removed; it quotes no email address):

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 P17-H10 follow-up: correct the recording claim in README.md:23.
FILES CREATED: /tmp/claude-1001/p17/erratum-2-before/README.md (the unchanged copy, made before the edit)
FILES MODIFIED: /home/majorandres/scholarchain/README.md (line 23 only). The earlier three files are as reported before this follow-up.
COMMANDS RUN: cp of README.md; grep -n -i "live" README.md; grep for recorded/P17-H8 claims; sed -n 838p; python3 -I /tmp/claude-1001/p17/lc2.py README.md; 12-digit, email and key scans; diff against the before-copy.
TEST RESULTS: none run (no sbt).
VALIDATION RESULTS:
- Link check: README.md has 169 relative links, 0 broken (README anchors are checked by the same script).
- 12-digit scan: no hits.
- Email scan: one pre-existing hit, README.md line 3. I added none, and did not print it.
- Key scan: no keys. The pattern's only hits are the word "task-definition" at lines 522, 526 and 543 (false positives).
- Other claims in README.md: none. The `live` grep hits are unrelated (lines 70, 143, 293, 493, 572, 577, 623, 663). Line 572 and 577 describe Phase 15 demonstration queries run by the human, not a demo-item recording. Row D19 (line 838) holds only the video placeholder.
- diff against the before-copy: one line changed (2 diff lines, one removed and one added).
ASSUMPTIONS: The correction is kept to a single line, so the Markdown table row stays intact. It names the orchestrator-notes.md path as `code` text, as the cell already did for P17-H8, rather than as a link. The P17-H8 citation earlier in the cell is kept, since it still correctly cites the human's statement.
RISKS: The cell is long, but it was already long, and it is still one table row.
MANUAL ACTION REQUIRED: None beyond the earlier note on recording P17-H10 in the gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The orchestrator diffs README.md against /tmp/claude-1001/p17/erratum-2-before/README.md. Then the human's Phase 17 gate.

Changed lines:

| file:line | Old text (short) | New text (short) |
|---|---|---|
| README.md:23 | "... on 2026-11-29 before the final cleanup, with 12, 13 and 19 live against the base stack (tables, vectors and dashboard still existed; runtime and analytics already off); and item 22b" | "... on 2026-11-29 before the final cleanup (corrected by P17-H10, `docs/agent-runs/phase-17/orchestrator-notes.md`, section "P17-H10": items 9, 12, 13 and 19 were recorded from archived local files, not live AWS reads, and are labelled ARCHIVED; items 10 and 20 were not live recordings either; the live recordings are only items 11, 14, 15, 18, the item 22 before-listing and item 22b); and item 22b" |
```

Orchestrator check of the follow-up: the before-copy has the sha256 recorded before routing (`0996d7fa…2f05`); `diff`
shows only line 23 changed, and only the clause above; README.md sha256 now `ac9a066ec5d44840…d857`; scan: no 12-digit
word, key, ARN with an account number, shortened ID or `/home/` path; email only the human's own at line 3; no "live
against the base stack" left; the `[HUMAN B4` markers are still at lines 22, 91, 580, 838 and 851. Subagent usage for
the follow-up: 88,649 tokens in total for the run; 5 tool uses; 19 s.
