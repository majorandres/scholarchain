factory-engineer's report. It is verbatim except for the "### Diff" block: the orchestrator replaced the agent's inline diff with a pointer to `diff-factory.patch`, which it generated from the working tree against `e793020`. The harness flagged the hand-back as containing settings.json-shaped text. That text is the agent's recommendation in open question 5, and the orchestrator did not act on it.

STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: Phase 13, tier 3, factory-engineer carry item (`docs/agent-runs/phase-13/prompt.md`, lines 199-204), with human decisions V-H9, V-H10 and V-H15 (`docs/agent-runs/phase-08/decisions.md`). Item 5 (the F1 `--profile` false block) comes from the orchestrator's task message.
FILES CREATED: none
FILES MODIFIED:
- docs/agents.md
- .claude/hooks/tests/cases.jsonl
- .claude/hooks/guard-dangerous.sh (the text of one block message; no rule changed)
COMMANDS RUN (exit status as observed):
- cp of 6 controlled files to /tmp/claude-1001/fe-p13-backup/, then sha256sum → 0
- python3 -I .claude/hooks/tests/run-hook-tests.py (before) → 0
- python3 -I .claude/hooks/tests/run-hook-tests.py --observe (before) → 0, 675 lines
- patch -R of the guard hunk of docs/agent-runs/phase-07/diff-housekeeping-02-factory.patch onto a scratch copy (rebuilds the pre-HK-7 guard) → 0
- Old and live guard, each fed the HK2-L20 hook-input JSON on stdin → old 2 (Class X1 shell-string-execution), live 2 (Class DT windows-or-module-launcher)
- bash -n .claude/hooks/guard-dangerous.sh right after the guard edit → 0
- Live guard fed f1-pipeline.json, f1-help.json and f1-emr.json → 2, 0, 2. Class F1 aws-profile on `--profile 'dblp-only'` and on `--profile 'enriched'`.
- python3 -I probe.py (stdin JSON only, nothing executed) on the forms of limits 10 to 14 → L10, L11, L11b, L12, L13a, L13b and L14a all returned 0 (pass). L14b returned 2 (P2), L14c returned 2 (DT dynamodb-delete).
- .claude/hooks/validate-agent-files.sh → 0, run twice, the second time after the last edit
- run-hook-tests.py (after) → 0. With --observe (after) → 0. Both outputs diffed against the before outputs: identical.
- run-hook-tests.py --check → 0. jq empty on .claude/settings.json → 0, on .mcp.json → 0.
- bash -n on all 4 hook scripts → 0 each. shellcheck on all 4 → 0.
- stat (modes). python3 -I -m py_compile run-hook-tests.py → 0.
- git status --short, git diff --stat, git diff → 0
- Blocked by the guard (my own command forms; not retried in the same form):
  - piping echo into bash → X1 pipe-to-shell
  - a for-loop whose grep pattern `\-\-profile` triggered F1. This is the same false block as item 5.
  - a jq program containing `.key` → K1 (documented false block)
  - a jq program with `$e` → X1 (documented false block)
  The Read tool was used instead.
TEST RESULTS: Hook suite, before and after, identical: TOTAL 675, PASS 672, FAIL 0, OPEN 3, STALE 0. Per class (total/pass/fail/open/stale), the same before and after:
- A1 11/11/0/0/0, A2 2/2/0/0/0, A3 1/1/0/0/0, C1 58/58/0/0/0, D1 1/1/0/0/0
- DT 102/99/0/3/0, E1 3/3/0/0/0, F1 22/22/0/0/0, FMT 6/6/0/0/0, G1 6/6/0/0/0
- J1 5/5/0/0/0, K1 82/82/0/0/0, K2 98/98/0/0/0, K3 27/27/0/0/0, M1 9/9/0/0/0
- N0 76/76/0/0/0, P1 17/17/0/0/0, P2 6/6/0/0/0, P3 1/1/0/0/0, S1 7/7/0/0/0
- T1 21/21/0/0/0, V1 21/21/0/0/0, W1 46/46/0/0/0, W2 4/4/0/0/0, W3 2/2/0/0/0
- W4 18/18/0/0/0, X1 16/16/0/0/0, X2 7/7/0/0/0

The OPEN cases are still HK2-O01, O02 and O03. The per-case before/after comparison (--observe: exit code, class and note for all 675 cases) shows no difference. No sbt was run: no checked path changed.
VALIDATION RESULTS:
- Validator output: `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 675)`, exit 0.
- JSON: `jq empty` passes on .claude/settings.json and .mcp.json.
- Shell syntax: `bash -n` and `shellcheck` are clean on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh.
- Modes: all four hooks and run-hook-tests.py are -rwxr-xr-x. No bit needed setting.
- Frontmatter: all 18 agent files have `name`, `description` and `tools`, and no name is duplicated.
ASSUMPTIONS:
- The "two inaccurate wording lines" are finding 7 of `review-report-housekeeping-02.md`: the guard's Why text at guard-dangerous.sh:1505-1507, and the docs/agents.md hook-table phrase. The "wrong before value" is finding 5 (HK2-L20). I confirmed it by running the pre-HK-7 guard rebuilt from the archived patch.
- The text of the V1 warning O02 is not in the repository; only prompt.md:203 names it. The rollback-writers table follows `.claude/commands/rollback.md` and the header of `scripts/rollback.sh`.
- I did not add the Debian dashed git helpers (such as `/usr/lib/git-core/git-push`) as a limit. V-H9 names only "a glob or brace in the command word". See the open questions.
RISKS:
- The guard edit is live now, before ratification, because hooks are read on every call. It changes only the Why text for the launcher row. Every other deny-table row prints a byte-identical message. The suite, the per-case comparison and `bash -n` were observed clean after the edit.
- Item 1 asked me to state that read-only IAM is the backstop. I documented that it does not cover the git forms, and does not cover limit 14 (the Windows `aws` uses the Windows-side profile). For those forms the permission prompt is the only backstop.
- "No session runs in bypass mode" is the human's operating rule. settings.json does not enforce it: it sets neither `defaultMode` nor `disableBypassPermissionsMode`. This session's context also said "auto mode is active". If auto mode approves commands without a prompt, the prompt backstop for limits 9 to 14 is weaker than documented. The human should check this.
- I left an untracked, gitignored `.claude/hooks/tests/__pycache__/`, created by my py_compile check (`.gitignore:20`). I did not delete it, because files change only through Write or Edit. The human may remove it.
- Rollback copies and probes are in /tmp/claude-1001/fe-p13-backup/ and /tmp/claude-1001/fe-p13-old/. That location can be cleared.
MANUAL ACTION REQUIRED: The human reviews and ratifies this diff, then restarts the session. Optional: remove `.claude/hooks/tests/__pycache__/`; decide on the open questions below.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human constitutional ratification and session restart. Until then the previously ratified agent system stays in force, apart from the guard message text, which is already live.

## Factory Engineer Report

Authority matrix: docs/agents.md, ratified: the matrix and path map; factory-engineer owns `docs/agents.md` and `.claude/**`. Work order: phase-13 prompt.md carry list, factory-engineer, tier 3. Human decisions: V-H9, V-H10 and V-H15 (phase-08/decisions.md).
Request: Phase-13 documentation only. Known limits 10 to 14, the HK2-L20 `before` fix and the two wording lines, the rollback writers, the aws-api retirement, and the F1 `--profile` false block.

### Changes
| File | Action | Reason |
|---|---|---|
| docs/agents.md | edit | Items 1, 3, 4 and 5. Finding 7, part 2: the hook-table phrase. A new Sources bullet. |
| .claude/hooks/tests/cases.jsonl | edit | Item 2, finding 5: HK2-L20 `before` changed from 0 to 2. This field is informational for closed cases, so no verdict changes. |
| .claude/hooks/guard-dangerous.sh | edit | Item 2, finding 7, part 1: the Why text of the launcher row. Message string only; no rule or exit code changed. |

### Privilege changes
None. No tool, ownership or autonomy widened or narrowed. No case went from allowed to blocked; every per-case exit code is unchanged. Item 5 is documentation only: the false block already existed.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1. Dangerous-command guard | held | PreToolUse guard-dangerous.sh, `onFailure: block` (settings.json:168-201). All classes pass, with the DT, T1, P1, A1 and S1 counts unchanged. |
| 2. Test-stop hook | held | verify-tests-ran.sh on Stop and SubagentStop (settings.json:220-241). File unchanged; V1 cases 21/21. |
| 3. Formatter | held | format-scala.sh, PostToolUse (settings.json:203-211). Unchanged; FMT 6/6. |
| 4. Secret-read denial | held | settings.json:32-75 and guard K1/K3. K1 82/82, K3 27/27. |
| 5. Terraform apply/destroy denial | held | settings.json:76-88 and guard T1 (21/21). |
| 6. Destructive AWS denial | held | settings.json:101-143 and guard A1, A2, S1 and DT. Gaps are documented as known limits 10 and 14. |
| 7. Force-push denial | held | settings.json:89-95 and guard P1 and DT. Gaps are documented as known limits 11 to 13 (V-H9 and V-H10 accept them). |

### Audits
- Collision: clean. There are 18 unique agent names and 5 unique commands, and none was changed. The settings hook matchers are unchanged (three PreToolUse matchers on disjoint tool names).
- Orphan: clean. All four hook scripts referenced by settings.json exist and are executable. The runner and cases file exist, and `--check` passes. The four MCP servers in .mcp.json are documented in the MCP table. The validator reports OK.
- One-writer-per-artifact: clean. Every edited path is owned by factory-engineer. The new rollback-writers table assigns `reports/deployments/**` to deploy-engineer and `docs/incidents/**` to incident-responder, `docs/agent-runs/**` to the human or orchestrator, and the AWS write to the human. These match the existing path map. No new path row.

### Checks
- JSON parse: `jq empty .claude/settings.json` → 0; `jq empty .mcp.json` → 0.
- Shell syntax: `bash -n` → 0 and shellcheck → 0, for each of the 4 hooks.
- Executable bits: format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py are all -rwxr-xr-x.
- Frontmatter: all 18 agents OK (name, description, tools).

Hashes (before → after):
- docs/agents.md: f522649c… → 1735b35e…
- cases.jsonl: 9f343cf7… → c57f709d…
- guard-dangerous.sh: 20f2c834… → e51806e7…

### Diff
[Replaced by the orchestrator: see `diff-factory.patch` in this folder. It covers `.claude/hooks/guard-dangerous.sh` (8 lines), `.claude/hooks/tests/cases.jsonl` (1 line, HK2-L20 `before` 0 to 2) and `docs/agents.md` (+93 lines: known limits 10 to 14 and their backstop paragraph, the rollback-writers table under decision 2, the F1 `--profile` false block, the aws-api MCP retirement known limit, a Sources bullet, and one hook-table phrase).] Neither CLAUDE.md nor factory-engineer.md changed, so there is no self-amendment.

### Open questions / escalations
1. The guard edit (item 2, finding 7) touches guard code, but only a message string with a row-id conditional. Every other row's output is byte-identical. The human should confirm that this fits "no new guard code". If not, restore guard-dangerous.sh from /tmp/claude-1001/fe-p13-backup/guard-dangerous.sh (sha256 20f2c834…).
2. Not done, because not in this work order: V-H10's "settings.json forms" (finding 6) and the missing Grep tool. This run also had no Grep tool, although the documented workarounds point to it.
3. Not added: the Debian dashed git helpers (`git-core/git-push`). The review puts them in the escalation-1 family, but V-H9 does not name them. The human can add them to limit 13 if wanted.
4. Item 5 (the F1 false block) rests on the orchestrator's instruction, not a recorded human decision. Ratifying this diff ratifies it.
5. Bypass and auto mode: consider `disableBypassPermissionsMode` in settings.json (a narrowing) in a later work order, and confirm how auto mode interacts with the permission-prompt backstop.

These changes take effect only after a human ratifies them and the session is restarted. The exception is the guard message text, which is already live because hooks are read on every call.

Ratification status: PROPOSED — NOT IN EFFECT
