factory-engineer's repair-round report. It is verbatim except for the "### Diff" block: this round's hunks are included in the regenerated `diff-factory.patch` against `e793020`. The harness flagged the hand-back as containing settings.json and permissions-shaped text. That text describes settings, and the orchestrator did not act on it.

STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: Phase 13 repair round, factory-engineer, documentation only: review finding 7 in `docs/agent-runs/phase-13/review-report.md`, under human decision J4 in `docs/agent-runs/phase-13/decisions.md`. Read together with my tier-3 report, `docs/agent-runs/phase-13/agent-report-factory-engineer-t3.md` (lines 53-54 and open question 5).
FILES CREATED: none
FILES MODIFIED: docs/agents.md (the only file changed this round; all changes made with the Edit tool)
COMMANDS RUN (each with the exit status I saw):
- grep and sed reads of decisions.md, review-report.md and the t3 report → 0
- grep in docs/agents.md for the known limits and backstop text → 0
- grep in .claude/settings.json for defaultMode, disableBypass, bypass and auto → 0. The only hit is the unrelated `Bash(aws emr put-auto-scaling-policy *)` deny rule at line 129. Neither mode key is present.
- jq '.permissions.allow' .claude/settings.json → 0. Shows 23 allow rules. None matches an alias, `python3`, `curl`, `ln`, `cmd.exe`, or a glob or `$'...'` command word.
- grep -i "auto mode" in docs/agents.md and CLAUDE.md, before the change → 1 (no match, as finding 7 says)
- mkdir and cp of docs/agents.md to /tmp/claude-1001/fe-p13-r1-backup/agents.md, then sha256sum → 0
- python3 -I .claude/hooks/tests/run-hook-tests.py (before) → 0
- the same with --observe (before) → 0, 675 lines
- .claude/hooks/validate-agent-files.sh (after) → 0. Run twice; the second run followed the last edit.
- run-hook-tests.py (after) → 0. Run twice; the second run followed the last edit.
- run-hook-tests.py --observe (after) → 0
- diff of the before and after outputs: suite → 0 (identical), observe → 0 (identical)
- diff -u of the backup against docs/agents.md → 1 (differences found, as expected)
- jq empty .claude/settings.json → 0; jq empty .mcp.json → 0
- bash -n on each of the 4 hooks → 0
- shellcheck on each of the 4 hooks → 0
- stat of the hooks and the runner → 0
- awk line-width check → 0
- sha256sum → 0
- git diff --stat and git status --short on the controlled paths → 0
- No sbt run (not a checked path, per the work order). No AWS command. No commit.
TEST RESULTS: The hook suite gave the same result before and after, and matches the expected counts: TOTAL 675, PASS 672, FAIL 0, OPEN 3 (HK2-O01, HK2-O02, HK2-O03), STALE 0. The per-class counts are unchanged; for example DT is 102/99/0/3/0, P1 17/17, T1 21/21, K1 82/82 and V1 21/21. The --observe output (exit code, class and note for all 675 cases) is byte-identical before and after.
VALIDATION RESULTS:
- Validator: `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 675)`, exit 0.
- JSON: jq empty passes on settings.json and .mcp.json.
- Shell syntax: bash -n and shellcheck are clean on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh.
- Modes: all four hooks and tests/run-hook-tests.py are -rwxr-xr-x. No bit needed setting.
- Frontmatter: the validator reports all 18 agents OK. No agent file changed.
- "auto mode" now appears in docs/agents.md (grep -c gives 2).
- Hashes:
  - docs/agents.md: 1735b35e… before, 6e749813… after.
  - settings.json: 98e5f383…, unchanged.
  - guard-dangerous.sh: e51806e7…, unchanged.
ASSUMPTIONS:
- "Which limits rely on the prompt": I list limit 9 and limits 10 to 14, which name the prompt explicitly. I also list limits 1 to 3, 7 and 8 through the general backstop sentence in the guard introduction. Those forms pass the guard and match no allow rule.
  - I left limit 5 out of the list. Its git forms may combine an environment-variable prefix with an allowlisted `git diff *` or `git log *`. I have not verified whether Claude Code applies those allow rules through such a prefix.
- The new text says only that auto mode "may approve such a command without a prompt". I did not state how auto mode treats hooks or deny rules, because I did not verify that in this run.
- My own run context again said that auto mode is active. That is a one-run fact, so it is in this report and not in docs/agents.md.
RISKS:
- docs/agents.md is a shared memory document, not a hook. The edit has no runtime effect until it is ratified and the session restarts. After that it changes only what agents are told.
- The tier-3 changes to guard-dangerous.sh and cases.jsonl are still unratified in the working tree. This round did not touch them.
- The stop hook did not refuse this run. I saw no `modules/**` message.
MANUAL ACTION REQUIRED: The human ratifies this diff together with the tier-3 factory diff at the gate (J4), then restarts the session.
- Rollback copy: /tmp/claude-1001/fe-p13-r1-backup/agents.md (sha256 1735b35e0eafd82cc80f5c3cd640aa23b9e90b703a9deb2de306d06ca3432a8c, the tier-3 version).
- Optional, from tier 3: remove `.claude/hooks/tests/__pycache__/`.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human constitutional ratification at the phase-13 gate, then a session restart. code-reviewer may recheck finding 7.

## Factory Engineer Report
Authority matrix: the ratified matrix and path ownership map in docs/agents.md. Its `docs/agents.md` row gives that file to factory-engineer. The change is directed by human decision J4 (phase-13/decisions.md, wave-4 stop) and review finding 7 (phase-13/review-report.md:68-71).
Request: Record J4's auto-mode limit as known limit 15, and correct the backstop paragraph so it no longer overstates the permission-prompt backstop.

### Changes
| File | Action | Reason |
|---|---|---|
| docs/agents.md | edit | Finding 7 and J4, in 5 hunks: (1) a Sources bullet citing J4; (2) a pointer to limit 15 in the guard-rules introduction, whose "default-mode permission prompts" sentence is the general prompt backstop; (3) "(but see known limit 15)" in limit 9; (4) the new known limit 15, placed directly after limit 14 so the numbered list stays contiguous; (5) a corrected backstop paragraph. Its bypass and `settings.json` sentences moved into limit 15, and its tail was rewrapped with no word changes. |

### Privilege changes
None. No tool, ownership or autonomy is widened or narrowed. No hook case changed from allowed to blocked; the per-case comparison is identical.

### Floor invariants
None of the enforcing files changed (settings.json and guard hashes unchanged), so every invariant is held: dangerous-command guard, test-stop hook, formatter, secret-read denial, Terraform apply and destroy denial, destructive AWS denial, force-push denial. Limit 15 now documents that the prompt layer behind these is weaker in auto or bypass mode.

### Audits
- Collision: clean. 18 unique agents and 5 unique commands, none changed. Hook matchers unchanged.
- Orphan: clean. The validator passes, all referenced hooks exist and are executable, and the four MCP servers are unchanged and documented.
- One-writer-per-artifact: clean. The only path edited is docs/agents.md, owned by factory-engineer. No path-map row changed.

### Diff
[See `diff-factory.patch`, regenerated against `e793020` after this round. This round's hunks are: a Sources bullet citing J4; "(no write command is allowlisted; known limit 15 covers auto mode)" in the guard-rules introduction; "(but see known limit 15)" in limit 9; the new limit 15; and the corrected backstop paragraph after limit 14.]

Neither CLAUDE.md nor `.claude/agents/factory-engineer.md` changed, so there is no self-amendment.

### Open questions / escalations
1. Limit 5 (git configuration injected through environment variables) is left out of limit 15's list. Whether its env-prefixed forms are auto-approved by the allow rules `git diff *` and `git log *` is unverified. The human may ask for it to be checked and added.
2. Carried from tier-3 open question 5, deferred by J4: a later work order could set `disableBypassPermissionsMode` (a narrowing) and decide how auto mode is used in this project.

Ratification status: PROPOSED — NOT IN EFFECT. It takes effect only after the human ratifies it and the session restarts.
