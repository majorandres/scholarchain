# Phase 07 side wave D, repair 02: code-reviewer re-review of README.md

Saved verbatim by the orchestrator from the subagent's final report. Orchestrator spot checks after receipt (read-only):
- Finding 1: README line 121, second sentence, contains `"Use the <agent> agent"` outside a code span. The third sentence puts the same phrase in backticks. The render effect is the reviewer's inference from CommonMark; nobody rendered the page.
- Finding 3: README line 154 reads "Section 1 lists the accepted commit of each accepted phase."

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Read-only re-review of /home/majorandres/scholarchain/README.md after documentation-engineer's repair round 2 (Phase 07 side wave D). Checked against docs/agent-runs/phase-07/readme-prompt.md, readme-repair-01-prompt.md (DR1, DR2), readme-repair-02-prompt.md (DR3, DR4, fixes 1 to 7), review-report-readme-2.md, the author's repair-02 report, logs/readme-r2-*.log, and spec README.md lines 800 to 838.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: No sbt command was run, by design. All results below are reported, not observed. readme-r2-validation.log shows `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)` with exit 0, `TOTAL 519  PASS 519  FAIL 0  OPEN 0  STALE 0` with exit 0, and G-015 got=2 (class P1). readme-r2-tables.log shows 11 tables with 0 problems; the catalog at line 125 has 9 header pipes and 20 lines. readme-r2-added-checks.log shows the heading at line 150, no 12-digit number, no phase-08 or phase-09 path, and "DR2 violations: none".
VALIDATION RESULTS: I read every source cited by this round's changes.
- Fix 6 quotes: README:138 matches docs/agent-runs/phase-04/prompt.md:159 character for character. README:144 matches docs/agent-runs/phase-07/readme-prompt.md:7 character for character. In GFM, the `**` in "(tests/**)" has no partner, so it renders as literal text and is not turned into bold.
- Fix 4: phase-03/reconciliation.md:14 says "Mismatches, routed as repair-01". phase-12/decisions.md:26 says "I-8. Fixed in repair-01". Globbing `phase-*/*repair*` finds no repair-01 file for Phase 03 (only repair-02 and repair-03) and no repair file at all for Phase 12. The example docs/agent-runs/phase-04/repair-01-orchestrator-notes.md exists. The phase-05 files match `part-*-repair*.md`.
- DR4: guard-dangerous.sh:1382-1385 blocks a `claude` command word as "X1 nested-agent-session". Lines 6 of human-gate.md in phases 01 to 05 and 12 name 2.1.316. Phase 06 names no version.
- My own greps found no "|" inside a code span in a table row, and none of these phrases: "not accepted", "no human-gate", "relabel", "committed together". They also found no email, /home/, /mnt/, personal name, 12-digit number, N/M slash count, grader or credit wording, or phase-08/09 path. "points" matches only the infra-engineer report section name "Human approval points".
- I read the author's checker script at /tmp/claude-1001/-home-majorandres-scholarchain/25aea9ec-89a7-4d4f-944e-72c79f034016/scratchpad/readme_check.py. It counts unescaped pipes per row against the header, which matches the order's verification rule.
ASSUMPTIONS: The README will be rendered as GitHub-flavoured Markdown (CommonMark raw-HTML rules plus GitHub's HTML sanitizer). I cannot render it, so finding 1 rests on the CommonMark open-tag rule, not on an observed render. That files cited under phases 03, 04 and 12 are tracked rests on the log and on the session-start git status, which lists only phase-07/08/09 as untracked under docs/agent-runs. I did not observe it with git.
RISKS: The author's checker calls `git ls-files` through subprocess. This is the same read-only process note as last round, not a README finding.
MANUAL ACTION REQUIRED: The orchestrator archives this verdict as docs/agent-runs/phase-07/review-report-readme-3.md. Findings 1 to 3 are optional one-line fixes. None blocks the side wave D human gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human gate for side wave D. Fixes for findings 1 to 3 are optional. If they are made, a quick re-check of README:121 and :154 is enough.

VERDICT: APPROVE

All 7 previous findings are closed. This round introduced no blocking regression. Three new minor findings remain.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR (non-blocking) | README.md:121, second sentence | Render with GFM. The text `is not a "Use the <agent> agent" sentence` is plain text, not a code span. | Under CommonMark (raw HTML, open tag), `<agent>` is an HTML open tag. GitHub's sanitizer strips tags not on its allowlist, so the sentence probably renders as `"Use the  agent" sentence`. The third sentence on the same line puts the same phrase in backticks, so the text was meant to be literal. This was introduced by this round's fix 6 rewording. | documentation-engineer | Grep `"Use the <agent> agent"\|`Use the <agent> agent`` on README.md gives 2 matches on line 121: one in quotes and one in a code span. Grep `<[A-Za-z]` gives no other match outside code spans or fences. Fix: wrap it in backticks as the third sentence does, or write `&lt;agent&gt;`. |
| 2 | MINOR (non-blocking) | README.md:121, third sentence | Apply the rule to rows 138 (test-engineer) and 144 (documentation-engineer). | "Where there is no archived `Use the <agent> agent` sentence, the instruction is either quoted from the course specification … or marked "illustrative"". Neither row has an archived "Use the" sentence, yet neither is spec-quoted or illustrative. Read literally, the reworded rule contradicts the sentence before it and those two rows. This is the same rule-versus-row mismatch as previous finding 6, in a much smaller form. | documentation-engineer | Grep `Use the \`?(…\|test-engineer\|documentation-engineer)\`? agent` over docs/agent-runs finds no match. Fix: start the sentence with "For the other agents with no archived …". |
| 3 | MINOR (non-blocking) | README.md:154 (step 1) | Read the README at the DR1 commit point with Phase 07 accepted. | "Section 1 lists the accepted commit of each accepted phase." Under DR3, line 41 now says the table "lists the phases accepted before Phase 07", and Phase 07's commit hash cannot appear in its own commit. Once Phase 07 is accepted, step 1 is false for Phase 07. The sentence does not mention Phase 07 and predates this round, but it fails DR3's requirement that the README be true both before and after the gate. | documentation-engineer | README:41 and :43-52 have no 07 row. Grep "each accepted phase" matches only line 154 (line 201 is hook output). Fix: "Section 1 lists the accepted commit of each phase accepted before Phase 07". |

CLOSURE OF PREVIOUS FINDINGS (review-report-readme-2.md)

| # | Status | Evidence |
|---|---|---|
| 1 DR3, Phase 07 wording (blocking) | CLOSED | Line 35 covers only `modules/rag` and `modules/services`; Glob `modules/{rag,services,storage}/**/*.scala` finds none today. It adds "`modules/storage` is built in Phase 07", which holds before and after the gate. Line 41 says the table "lists the phases accepted before Phase 07" (00 to 06 and 12, all accepted earlier) and points to `docs/agent-runs/phase-07/human-gate.md`, as DR3 orders. Line 54 states only the work order, the build "as it stands" (build.sbt:35, 318, 321-323 confirm all three items), and that Phases 8 to 11 and 13 to 17 have not run (phase-08 and phase-09 hold only prompt.md). No sentence says Phase 07 has no human-gate.md or is not accepted, and none states its decision. Lines 135 and 144 cite phase-07 files, which hold in both cases. See new finding 3 for one sentence that does not mention Phase 07. |
| 2 Pipe in code span (blocking) | CLOSED | Line 139 reads "`VERDICT:` followed by APPROVE or REQUEST_CHANGES". Grep `^\|.*[^ \-]\|[^ \-]` finds no pipe without a space on either side in any table row. readme-r2-tables.log reports 0 mismatches over 11 tables. |
| 3 List break | CLOSED | Lines 58 and 59 are separate bullets. |
| 4 Repair work orders | CLOSED | Line 208 names both exceptions (phase-03/reconciliation.md; phase-12/decisions.md, item I-8) and warns that `repair-*.md` matches non-orders, with an example file that exists. Every claim was checked against the files. |
| 5 Claude Code version (DR4) | CLOSED | Line 156 says the version to install is `2.1.329 (Claude Code)`, "observed by the human with `claude --version` in WSL on 2026-11-20 … so no agent observed it". In line 297 the value is described as the version used for the current work and the one to install, the status is "Observed by the human, 2026-11-20 (WSL). Not run by an agent", and the phase-record versions are kept. Line 316 reads "Phases 01 to 05 and 12 … (Phase 06 records none)", which matches grep. No agent is credited with observing the version. |
| 6 Illustrative rule | CLOSED (residual: new findings 1 and 2) | Rows 138 and 144 now cite phase-04/prompt.md line 159 and phase-07/readme-prompt.md line 7, both verbatim. Their "Illustrative" labels are gone, which follows the human's preferred citation option. |
| 7 git in requirements | CLOSED | Line 322 lists "the JDK, sbt, Python 3, `git` and … a signed-in Claude Code". |

Rules recheck:
- Secrets and personal data: none found.
- Wording addressed to graders: none.
- Slash counts: none.
- DR2: the new citations this round (phase-03/reconciliation.md, phase-04/prompt.md, phase-04/repair-01-orchestrator-notes.md, phase-12/decisions.md, phase-07/readme-prompt.md, and phase-07/human-gate.md as a pointer) are tracked or under phase-07 (reported, not observed). None is under phase-08 or phase-09.
- Regressions: none beyond findings 1 to 3. Every table's pipe count matches its header row (verified by the reported log and my grep). The bold in the test-engineer quote pairs correctly.

FINDINGS BY OWNER
documentation-engineer: 1, 2, 3

Relevant files:
- /home/majorandres/scholarchain/README.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/readme-repair-02-prompt.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-04/prompt.md (line 159)
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/readme-prompt.md (line 7)
- /home/majorandres/scholarchain/docs/agent-runs/phase-03/reconciliation.md (line 14)
- /home/majorandres/scholarchain/docs/agent-runs/phase-12/decisions.md (line 26)
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh (lines 1382-1385)
```
