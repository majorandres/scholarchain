# Phase 07 side wave D, repair 01: code-reviewer re-review of README.md

Saved verbatim by the orchestrator from the subagent's final report. Orchestrator notes after receipt (read-only):
- Finding 2 confirmed: `grep -n 'APPROVE | REQUEST_CHANGES' README.md` matches line 138, the code-reviewer catalog row.
- Finding 3 confirmed: the orchestrator saw the same joined line in `logs/readme-r1-added-checks.log` (README line 58) before the review.
- Finding 1 matches the orchestrator's own observation that the new "Source state" note conflicts with DR1's commit point. That observation was not given to the reviewer.
- The orchestrator's wider wording grep in `logs/readme-r1-catalog-wording.log` matched README line 262 only on the verb "marks" ("That marks new files as intent-to-add"). That match is not about grading.

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Read-only re-review of /home/majorandres/scholarchain/README.md after documentation-engineer's repair round 1 (Phase 07 side wave D). Checked against docs/agent-runs/phase-07/readme-prompt.md, readme-repair-01-prompt.md (DR1, DR2, fixes 1 to 13, two "Also" items), review-report-readme.md, the author's repair report, logs/readme-r1-*.log, and spec README.md lines 800 to 838 plus Phase 9.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: No sbt command was run, by design. These results are reported, not observed. logs/readme-r1-validation.log shows `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)` with exit 0, the line `TOTAL 519  PASS 519  FAIL 0  OPEN 0  STALE 0` with exit 0, and G-015 got=2. logs/readme-r1-added-checks.log shows one heading match at line 149, no 12-digit number, and no phase-08 or phase-09 path.
VALIDATION RESULTS: I read every cited source.
- Spec checkout: /mnt/c/Users/junio/Desktop/cs441_project/ScholarChain/README.md (a guard REF_ROOT, guard-dangerous.sh:339). The rag-engineer quote is verbatim at spec line 1497, under "## Phase 9: implement the runtime collaboration-analysis agents" at line 1484.
- Cloud state: phase-12/human-gate.md:39-40, 60; infra/terraform/bootstrap/main.tf:24, 33; variables.tf:10.
- Toolchain records: phase-00 and phase-01 toolchain-versions.txt; the "Claude Code" line 6 in the human-gate.md of phases 01 to 05 and 12. Phase 06 names none.
- Phase 02 citations: decisions.md:3 (override rule), 16 P2 decisions; prompt.md:54-55 (decisions O and P), lines 73-79 (gate checklist); human-gate.md:12, 58.
- Report sections: all 17 "Then add" lists in .claude/agents/*.md match the catalog, and factory-engineer.md:124-176 matches its row.
- Build: build.sbt:18, 27-36, 268, 301-331.
- Tables: .mcp.json and settings.json match section 7.
- Catalog: 18 rows; tools and models match (readme-r1-catalog-wording.log, spot-checked).
- Rules: no personal path, name, email or 12-digit number; no N/M slash; no wording addressed to graders.
ASSUMPTIONS: I have no git tool. That a cited docs/agent-runs file is "tracked at HEAD" is taken from readme-r1-added-checks.log:45-70 (reported, not observed). That Phase 7's accepted commit will contain modules/storage sources and phase-07/human-gate.md is inferred from phase-07/prompt.md (waves 1 to 4, L5, L11) and from the Phase 06 commit pattern, where the gate file is inside the accepted commit fd6cd14. I assumed GitHub-flavoured Markdown rendering for findings 2 and 3.
RISKS:
- The author's report lists `ls`, `cat`, `sed`, `awk`, `git ls-files` and a scratch Python checker. documentation-engineer.md:31-36 restricts Bash to replay, link checks, sha256sum and git status/log/rev-parse/diff. These calls were read-only, and readme-prompt.md asked for a checker script. This is a process note, not a README finding.
- The current Claude Code client version remains unrecorded (finding 5).
MANUAL ACTION REQUIRED: The orchestrator archives this verdict as docs/agent-runs/phase-07/review-report-readme-2.md. Finding 1 may need a human ruling on how the README describes Phase 07 in the accepted case, because DR1 covers only the not-accepted case. To close finding 5, the human may supply observed `claude --version` output.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: documentation-engineer repairs findings 1 and 2 (and preferably 3 to 7) in README.md, then a code-reviewer re-review, then the human gate for side wave D.

VERDICT: REQUEST_CHANGES

Two new blocking findings came from the repair. Both are one-line fixes. All 13 earlier findings and both "Also" items are closed or closed-as-ordered, except finding 4, which is partly fixed because of finding 2 below.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR (blocking) | README.md:35; also 41 and 54 | Read the README at the DR1 commit point, which is the accepted Phase 7 commit. | Line 35 is new in this repair. It says "`modules/storage`, `modules/rag` and `modules/services` contain no source files yet". An accepted Phase 7 necessarily adds modules/storage/src/** (prompt.md waves 1 to 4: ports, fakes, adapters, `LoadMain`), so the sentence is false in the commit DR1 mandates. Line 54 says "Phase 07 has … no `human-gate.md`, so it is not recorded as accepted", and line 41 says only phases with a recorded decision are listed. At that commit, phase-07/human-gate.md exists and records ACCEPTED, and the table (lines 43-52) has no 07 row. DR1's relabel rule covers only the not-accepted case. | documentation-engineer (wording for the accepted case may need a human ruling) | Today, Glob `modules/storage/**/*.scala` returns none, so line 35 is true now. phase-07/prompt.md:88-94, 168-177, 207-228. The Phase 06 gate files are in accepted commit fd6cd14 (git log). Fix: limit line 35 to rag and services, or say "before Phase 07". Word lines 41 and 54 so they hold when Phase 07 is accepted. |
| 2 | MAJOR (blocking) | README.md:138 (code-reviewer row, "Expected report" cell) | Render the README with GFM (GitHub). | The cell contains `` `VERDICT: APPROVE | REQUEST_CHANGES` ``. In GFM tables an unescaped `|` splits the cell even inside a code span, and cells beyond the 8 header columns are dropped. The rendered cell ends at "then `VERDICT: APPROVE" with a stray backtick. "REQUEST_CHANGES", the ranked FINDINGS table, FINDINGS BY OWNER, and the `.claude/agents/code-reviewer.md` citation are lost. That is the content first-round finding 4 required for this row. | documentation-engineer | Grep `APPROVE \| REQUEST_CHANGES` finds exactly 1 match (line 138). It is the only in-span pipe in a table (Grep `\| [A-Za-z_./-]+\``). Fix: write `APPROVE \| REQUEST_CHANGES` (escaped pipe) or "APPROVE or REQUEST_CHANGES". |
| 3 | MINOR (non-blocking) | README.md:58 | Render section 1. | "…not applied (same file).- `scripts/` holds `plan.sh`…" has no line break before the second bullet. The scripts bullet merges into the Cloud state bullet, so the list shows 2 items instead of 3. This regression came with the finding 3 rewrite. | documentation-engineer | readme-r1-added-checks.log:38 shows the joined line. Fix: newline before "- `scripts/`". |
| 4 | MINOR (non-blocking) | README.md:207 | A person looks for the repair work orders of Phase 03 or Phase 12, using the stated patterns. | Phase 03 repair-01 was routed through reconciliation.md (R-1 to R-5), and Phase 12 repair-01 (line 52 says "ACCEPTED after repair-01") through decisions.md I-8. Neither has a file matching `repair-*.md` or `part-*-repair*.md`. So "the repair work orders are in the same directory. Their names follow patterns" is incomplete. Also, `repair-*.md` matches non-orders: phase-04/repair-0N-orchestrator-notes.md and phase-01/repair-05-decisions.md. | documentation-engineer | Globs of phase-03/*.md and phase-12/*; phase-03/human-gate.md:32; phase-03/reconciliation.md:14; phase-12/decisions.md:26. Fix: add one clause naming these two cases. |
| 5 | MINOR (non-blocking) | README.md:155, 315 | Spec step 2: "Install the documented Claude Code version." | Step 2 lists what each record names (accurate) but never says which version to install. Line 315 says "Later phases record the Claude Code version in their `human-gate.md`", but Phase 06 does not, as lines 155 and 296 themselves say. Fix 8's "current client version from your version log" could not be met: readme-versions.log has no claude line, and the guard blocks `claude --version` (X1). | documentation-engineer (the human can supply the observed `claude --version`) | Grep "Claude Code" over phase-*/human-gate.md finds no phase-06 match. readme-versions.log has no claude line. |
| 6 | MINOR (non-blocking) | README.md:120, with rows 137 and 143 | Apply line 120's own rule: "illustrative" only "where no archived work order uses the agent". | phase-04/prompt.md:159 assigns test-engineer adversarial tests, and test-engineer reports are archived (phase-04/agent-report-test-repair-0N.md). phase-07/readme-prompt.md:7 names documentation-engineer as owner, and DR2 allows phase-07. Both rows are still "Illustrative", which contradicts the stated rule and readme-prompt.md item 3 ("from a real work order where one exists"). This predates the repair and was missed in round 1. | documentation-engineer | Grep "Use the (test-engineer\|…)" over docs/agent-runs finds no sentence of that form, so the fix is either to reword line 120 to "no archived 'Use the <agent> agent' sentence" or to cite phase-04/prompt.md:159 and readme-prompt.md:7. |
| 7 | MINOR (non-blocking) | README.md:321 | Run the section 5 exercise using only the items line 321 lists. | Line 321 says the exercise, `sbt check` and the validation commands need nothing below "except the JDK, sbt, Python 3 and … a signed-in Claude Code". The exercise runs `git switch`, `git show`, `git add -N` and `git diff` (lines 239, 246, 265-268), and `git` is an item in the table below (line 369). | documentation-engineer | Read lines 239-269 and 369. |

CLOSURE OF EARLIER FINDINGS (review-report-readme.md)

| # | Status | Evidence |
|---|---|---|
| 1 Replay diff | CLOSED | README:262-271. Gives `git add -N .` (intent-to-add) in the replay branch before `git diff --stat efdf605… -- . ':!docs/agent-runs'`, with `git status --short --untracked-files=all` as a cross-check. Replayed and not-replayed parts are labelled. |
| 2 Claude Code sign-in | CLOSED | Lines 75, 157 (step 3: login, pinned models, subscription or ANTHROPIC_API_KEY, `/status`, the key-line wording as ordered), 219, 321, 348, and the `claude` row at 368 with `claude --version` and `/status`. |
| 3 Cloud state | CLOSED (rendering defect, new finding 3) | Line 58 matches phase-12/human-gate.md:39-40 (2026-11-19, admin profile, 7 added, 0 changed, 0 destroyed, prevent_destroy) and :37 (two signed, unapplied plans). It uses the bucket pattern `scholarchain-tfstate-<account-id>` (bootstrap/main.tf:24, var.project default "scholarchain"). No account ID appears. |
| 4 Expected report fields | PARTLY FIXED | In source, all 18 rows give the contract fields plus each agent file's extra sections, and the code-reviewer row gives the contract fields first and cites code-reviewer.md. When rendered, the code-reviewer row is truncated (new finding 2). |
| 5 Heading | CLOSED | Line 149 is exactly `## Reproducing the agentic workflow`. The contents link at line 12 matches its anchor. |
| 6 rag-engineer row, phases 8 and 9 | CLOSED | Line 135 quotes spec line 1497 verbatim and cites the Phase 9 section, with no "Illustrative" label. Line 54 says Phases 8 to 11 have not run yet; Glob finds only prompt.md in phase-08 and phase-09, and neither is cited. |
| 7 Phase 7 drift | CLOSED per DR1 (accepted-case statements, new finding 1) | Line 54 states the DR1 basis and the relabel rule. build.sbt:35, 318-325 match lines 63, 94, 134 and 351. |
| 8 Versions | CLOSED (residual, new finding 5) | Lines 155 and 296 match both toolchain files and the human-gate line-6 entries. The "no sbt, Python or git" statement for phase-01 is correct. |
| 9 Citations | CLOSED | Line 249 cites decisions.md line 3. Line 315 cites prompt.md decision P (prompt.md:55), and line 300 cites decision O (prompt.md:54). |
| 10 Docker | CLOSED | Lines 74, 313 and 367 match readme-versions.log:25-34. |
| 11 test-engineer remark | CLOSED | Lines 209 and 224 now state only what the directory holds. Glob finds no test report in phase-02. |
| 12 Terraform init | CLOSED | Line 139 is the only `terraform validate` (readme-r1-added-checks.log:21-23). |
| 13 Repair work orders | CLOSED as ordered (residual, new finding 4) | Line 207 uses the three patterns the human specified. |
| Also: hook-case count | CLOSED | Line 185 hard-codes no number and shows the `TOTAL N  PASS N  FAIL 0  OPEN 0  STALE 0` format, which matches readme-r1-validation.log:37. |
| Also: GitHub MCP variable | CLOSED | Line 329 keeps `GITHUB_PERSONAL_ACCESS_TOKEN`, matching .mcp.json:7. |

Rules recheck:
- Secrets and personal data: none. No secret value, account ID, email, personal name or personal path.
- Wording: nothing addressed to graders, reviewers or judges.
- Counts: no slash counts.
- DR2: holds. Every cited docs/agent-runs file is tracked at HEAD or under phase-07 (reported in the log), and no phase-08 or phase-09 path is cited.

FINDINGS BY OWNER
documentation-engineer: 1, 2, 3, 4, 5, 6, 7
human: 1 (ruling on the accepted-Phase-7 wording, if needed), 5 (optional: supply observed `claude --version`)

Relevant files:
- /home/majorandres/scholarchain/README.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/readme-repair-01-prompt.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/prompt.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/logs/readme-r1-added-checks.log
- /home/majorandres/scholarchain/docs/agent-runs/phase-03/reconciliation.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-12/decisions.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-04/prompt.md
- /mnt/c/Users/junio/Desktop/cs441_project/ScholarChain/README.md (spec, lines 800 to 838, 1484 and 1497)
```
