STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: Phase 07 side wave E, follow-up 02, Part 1 (`docs/agent-runs/phase-07/housekeeping-02-prompt.md`), routed by human decision V-H4 (`docs/agent-runs/phase-08/decisions.md`). Findings HK-1 to HK-4 and HK-7 come from `docs/agent-runs/phase-07/review-report-housekeeping.md`.
FILES CREATED: none in the repository. Scratch files only, under /tmp/claude-1001/-home-majorandres-scholarchain/54e12a84-30e0-48d3-a8ef-888e8db93190/scratchpad/fe-hk02/: my rollback copies in backup/, probe.py, cmds.txt, gen_cases.py, new-cases.jsonl, compare.py, classcount.py, observe-before.jsonl, observe-after.jsonl, run-after.txt, run-final.txt and run-final2.txt, the old-hook and mutant copies (oldhooks/, mutA/, mutB/), and old-runner.py, mutA-runner.py and mutB-runner.py. A `__pycache__` directory that my `py_compile` check created in `.claude/hooks/tests/` has been removed.
FILES MODIFIED:
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh: new last DT row, `windows-or-module-launcher`, checked in a second pass after every category row. It blocks `git.exe`, `aws.exe` and `python -m awscli` with any arguments, and gives its own Action text. Header comments now describe the row and known limits 8 and 9. No existing rule changed.
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl: G-011 to G-014 and G-145 now assert the DT row text, with exit codes unchanged. 42 new HK2-* cases and one comment line are appended.
- /home/majorandres/scholarchain/.claude/hooks/tests/run-hook-tests.py: new optional case field `variant: "no-deny-table"`. It runs the guard's own embedded program with its single `check_deny_table(norm, what)` call removed, which gives a direct P1 test (HK-2).
- /home/majorandres/scholarchain/.claude/settings.json: five new `permissions.deny` rules: `Bash(git.exe *)`, `Bash(*git.exe *)`, `Bash(aws.exe *)`, `Bash(*aws.exe *)`, `Bash(*-m awscli*)`.
- /home/majorandres/scholarchain/docs/agents.md: one Sources bullet; the launcher row in the guard row of the hook table; one harness bullet for `variant`; known limits 8 (HK-3) and 9 (HK-4); one false-block bullet for the launcher row and the new deny rules.
COMMANDS RUN (observed exit status):
1. `cat housekeeping-02-prompt.md; grep -n V-H4 -A 30 phase-08/decisions.md` → 0
2. `cat review-report-housekeeping.md` → 0
3. `sed -n 1,80p` prior report; `wc -l`; `ls -la` hooks and the orchestrator backups → 0
4. Backup with `S=...; mkdir -p $S/backup && cp ...` → BLOCKED by the guard, class `W4 unresolvable-shell-write` (a `$VAR` write target; documented false block). Reran with literal paths.
5. `mkdir -p .../fe-hk02/backup && cp <5 files> ... && sha256sum ...` → 0. The current files matched the orchestrator's backup-hk02 copies byte for byte.
6. `sed`/`grep` on the guard tail and helper functions; `grep` on the validator; `cat settings.json` → 0
7. `python3 -I -c` listing the existing cases that touch P1 force push, `.exe` or `awscli` → 0
8. Reproduction: `probe.py <live guard> cmds.txt` → 0. Before the change, every reported HK-1, HK-7, HK-3 and HK-4 input returned exit 0. The only exception was `bash -c 'git.exe status'`, which returned 2 under X1. No command was executed; only hook-input JSON was piped.
9. Three Edit-tool edits to the guard, then `bash -n guard` → OK, and `run-hook-tests.py` → 0, `TOTAL 633 PASS 633 FAIL 0 OPEN 0 STALE 0`
10. `probe.py <new guard> cmds.txt` → 0. Every launcher form returns 2 and every neighbour returns 0.
11. Runner edits; `gen_cases.py > new-cases.jsonl`; `run-hook-tests.py --cases new-cases.jsonl -v --stderr` → 0 (42 cases: 39 PASS, 3 OPEN)
12. `grep -c '..."git push...' cases.jsonl` → BLOCKED by the guard, class `P1 git-push` (quoting-policy false block). I used the Edit tool instead.
13. Edit-tool changes to G-011 to G-014 and G-145. Then `cat new-cases.jsonl >> cases.jsonl` and `tail -n 43 | cmp` → identical, 696 lines.
14. Edit `settings.json`; guard header edits; `bash -n` → OK; full suite → 0, `TOTAL 675 PASS 672 FAIL 0 OPEN 3 STALE 0`
15. Before and after over the 633 existing cases: old guard through a scratch runner (HOOK_DIR = backups, REPO = real repo) with `--observe`, new guard with `--observe`, then `compare.py` → 0 exit-code changes and 0 Class-line changes. The old guard with the old cases, with verdicts, gave `TOTAL 633 PASS 633 FAIL 0 OPEN 0 STALE 0` (run in the background, exit 0).
16. Mutation tests, first attempt: exit 1, a harness error from my omission of `--cases`. Second attempt → completed. Mutant A (P1 force branch disabled): HK2-P01 to P05 FAIL, while G-011 to G-014 and G-145 PASS. Mutant B (DT git-force-push row disabled): G-011 to G-014 and G-145 FAIL, while HK2-P01 to P07 PASS.
17. `grep -n "...initiateDatabaseReset..." docs/agents.md` → BLOCKED by the guard, class `DT neptune-fast-reset` (documented false block). The Grep tool is not available in this session, so I reran with a grep pattern that contains no guarded phrase → 0.
18. docs/agents.md edits (Edit tool)
19. `bash -n` on all 4 hook scripts → all OK. `shellcheck` on all 4 → exit 0. `jq empty` on settings.json and .mcp.json → OK. `python3 -m json.tool settings.json` → OK. `stat` → modes below. `py_compile` runner → OK. `validate-agent-files.sh` → exit 0.
20. `rm .../__pycache__/run-hook-tests.cpython-*.pyc` → BLOCKED by the guard, class `W4` (glob target). `ls`, then `rm` with the literal name and `rmdir` → 0
21. A combined command with jq `$e` → BLOCKED by the guard, class `X1 indirect-execution` (documented false block). Split into literal commands: suite → 0; `jq -c .hooks`, `jq -r '.mcpServers|keys[]'`, `ls` agents and commands, `grep name/tools` → 0
22. Inline Python with `set(` → BLOCKED by the guard, class `K2 env-dump` (decision X-06-5 false block). Reran as a script, `classcount.py` → 0
23. `diff -u` of each changed file against my backups → 1 (differences shown; expected)
24. Runner docstring whitespace fix; `--check` → 0, "cases file OK (675 cases)"; `-k HK-2` → 0, 7/7
25. Cases whitespace fix (Edit with replace_all). Final `diff` of cases against the backup: only lines 16-19 and 150 changed, plus the appended block, and `cmp` says the appended block is identical. Suite → 0, `TOTAL 675 PASS 672 FAIL 0 OPEN 3 STALE 0`. `validate-agent-files.sh` → 0.
Not run: any sbt command, any AWS or git command other than `git status`, and any command taken from a case.
TEST RESULTS:
- Baseline before the change, observed by me with the old guard and old cases: `TOTAL 633 PASS 633 FAIL 0 OPEN 0 STALE 0`. This matches the orchestrator's baseline.
- After the change, observed: `TOTAL 675 PASS 672 FAIL 0 OPEN 3 STALE 0` (runner exit 0).
- Per-class lines that changed (total/pass/fail/open/stale):
  - DT: 75/75/0/0/0 → 102/99/0/3/0
  - P1: 11/11/0/0/0 → 17/17/0/0/0
  - N0: 67/67/0/0/0 → 76/76/0/0/0
  - Every other class line is unchanged: A1 11, A2 2, A3 1, C1 58, D1 1, E1 3, F1 22, FMT 6, G1 6, J1 5, K1 82, K2 98, K3 27, M1 9, P2 6, P3 1, S1 7, T1 21, V1 21, W1 46, W2 4, W3 2, W4 18, X1 16, X2 7, all passing.
- The 3 OPEN cases are the HK-3 and HK-4 known limits, recorded deliberately (see below).
- Existing 633 cases: 0 exit-code changes and 0 Class-line changes. Five `expect_stderr` assertions were changed on purpose for HK-2 (G-011, G-012, G-013, G-014 and G-145, from "P1 force-push"/"P1" to "Class: DT git-force-push: Git force push").
- New case ids and expected exit codes:
  - HK2-L01 to HK2-L21 → 2 (launcher row, HK-7): `git.exe status`, `git.exe push origin main`, a quoted `/mnt/c/Program Files/.../git.exe`, `sudo git.exe`, `GIT.EXE`, `aws.exe s3 ls`, an escaped `/mnt/c/Program\ Files/.../aws.exe`, `env AWS_PROFILE=scholarchain-ro aws.exe`, `'aws.exe'`, `aws.exe kms schedule-key-deletion`, `python3 -m awscli`, `python -m awscli --version`, `python3.12 -m awscli`, `/usr/bin/python3 -Im awscli`, `python3 -mawscli`, `env python3 -m awscli`, `python3 -m awscli.__main__`, `py.exe -m awscli`, `python.exe -m awscli`, `bash -c 'git.exe status'`, `cmd.exe /c git.exe status`.
  - HK2-H01 to HK2-H03 → 2: the three HK-1 inputs (`git.exe clean -fdxe.keep`, `git.exe push -foci.skip origin main`, `git.exe -c alias.p=push p --force origin main`). All three now report "DT windows-or-module-launcher".
  - HK2-P01 to HK2-P05 → 2, with `expect_stderr` "Class: P1 force-push (floor 7)" under variant no-deny-table: the inputs of G-011 to G-014 and G-145.
  - HK2-P06 → 2, "Class: P1 git-push", no-deny-table (`git push origin main`; the non-force branch).
  - HK2-P07 → 0, no-deny-table (`git status`; the variant still allows normal work).
  - HK2-N01 to HK2-N08 → 0: `git status`, `git log --oneline -1`, `AWS_PROFILE=scholarchain-ro aws --version`, `aws --profile scholarchain-ro --version`, `aws sts get-caller-identity`, `python3 -m pip --version`, `python3 -m pip show awscli`, `python3 -m json.tool .mcp.json`.
  - HK2-O01, HK2-O02 (HK-3) and HK2-O03 (HK-4): status open, before 0, target 2. Observed 0, reported as OPEN.
- How the direct P1 test reaches P1 (HK-2): for every real input, DT's force-push detection is a superset of P1's force branch, so P1's branch is unreachable through the live guard. Rather than add a bypass switch to the live guard, the runner gained a test-only `variant`. For such a case it reads `guard-dangerous.sh`, extracts the embedded Python between `<<'PY' || true` and `PY`, and replaces the single line `    check_deny_table(norm, what)` with `pass`. If that line is not found exactly once, the case fails as a harness error. It then runs the program the same way the guard's last line does (`python3 -I -c "$GUARD_PY"`), with the same stdin, environment and cwd. The mutation tests (command 16) show that P1 regressing alone fails HK2-P01 to P05, and DT regressing alone fails G-011 to G-014 and G-145.
VALIDATION RESULTS:
- JSON: `jq empty .claude/settings.json` OK; `jq empty .mcp.json` OK; `python3 -m json.tool .claude/settings.json` OK.
- Shell syntax: `bash -n` OK on guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh and validate-agent-files.sh. `shellcheck` on all 4: exit 0. `bash -n` on the guard was run after every guard edit, before anything else.
- Executable bits: 755 on all 4 hook scripts and on tests/run-hook-tests.py. cases.jsonl is 644 (data). Nothing needed setting.
- Frontmatter: `validate-agent-files.sh` → "validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 675)". Every agent file has name and an explicit tools field (grep listing above). code-reviewer has `Read, Grep, Glob` only. No agent or command file was touched.
ASSUMPTIONS:
- Authority: the ratified matrix and path map in docs/agents.md (factory-engineer owns `.claude/hooks/**`, `.claude/settings.json` and `docs/agents.md`; phase-01 ratification, R1), the human's decision V-H4, and the work order's Part 1.
- Python spellings, at the work order's request for "any version-suffixed spelling you judge reasonable": basenames matching `^(python|pypy)[0-9.]*w?(\.exe)?$` or `^pyw?(\.exe)?$`. That covers python, python3, python3.12, python2.7, pythonw, pypy3, python.exe, py, py.exe and pyw. The module must be `awscli` or `awscli.*`, given as `-m MOD`, `-mMOD`, or after a no-argument option cluster (`-Im MOD`, `-ImMOD`), anywhere later in the same segment (fail closed).
- "Program is git.exe/aws.exe" is matched on every word of a segment, not only the command word. This follows DT's existing convention, so wrappers, `cmd.exe /c` and quoted or `bash -c` text are covered.
- The launcher row runs after all category rows, so the existing HKE-D16, D17, D25, D36, D42, D50, D51, D57, D63 and D67 cases keep their category messages.
- HK-3 and HK-4 are recorded as `status: open` cases. They are known limits with a target of 2, so a future fix shows up as STALE. If the human prefers no open cases, delete HK2-O01 to O03 and OPEN returns to 0.
RISKS:
- The guard and settings edits are live now. Rollback copies, outside the repository (sha256 before → after):
  - guard-dangerous.sh: d7953f2f…d518 → 20f2c834…f6e6
  - cases.jsonl: ae5af6b0…81ce → 9f343cf7…4594
  - run-hook-tests.py: f33de252…93ba → 2216fcf7…3b26
  - settings.json: bf315460…9487 → 98e5f383…eb88
  - docs/agents.md: 196b821e…fadb → f522649c…d7b2
  - The "before" hashes equal the orchestrator's backup-hk02 copies. My copies are in /tmp/claude-1001/-home-majorandres-scholarchain/54e12a84-30e0-48d3-a8ef-888e8db93190/scratchpad/fe-hk02/backup/. The scratch directory can be cleared.
- New false blocks, all disclosed in docs/agents.md:
  - (a) Any word whose basename is `git.exe` or `aws.exe`, such as `which git.exe`, `ls /mnt/c/.../git.exe`, or echo and grep text naming them.
  - (b) A python word followed later in the segment by `-m awscli`, including as script arguments (`python3 x.py -m awscli`).
  - (c) The settings deny rules also deny any command whose text contains `git.exe `, `aws.exe ` or `-m awscli`, such as a grep for them.
  - `python3 -m pip show awscli` stays allowed.
- The runner now starts one more kind of process for variant cases: python3 running a modified copy of the guard's own program. It still never runs a command taken from a case, and the live guard has no switch.
- The guard's documented workaround "Use the Grep tool" was not available to me: this session had no Grep tool, although factory-engineer.md lists Grep. I used plain grep with patterns that contain no guarded phrase.
MANUAL ACTION REQUIRED:
1. Human ratification of this constitutional change (guard, cases, runner, settings.json, docs/agents.md), then a session restart.
2. Decide on the escalations below (glob and brace command words; other Windows interop launchers).
3. Optional human-level mitigation outside the repository, as the reviewer suggested: WSL `/etc/wsl.conf` `[interop] enabled=false`.
4. The human commits. I committed nothing.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. Six guard blocks were hit during the run (commands 4, 12, 17, 20, 21 and 22). Each is a documented false block, and each was handled with the guard's stated alternative (literal path, Edit tool, a pattern with no guarded phrase, a literal file name, literal commands, a script file). None was worked around. The SubagentStop outcome was not observable before hand-back. My changes are outside the checked paths. If the stop is refused, it can only be because of the parallel Phase 8 wave 3 changes under modules/**, tests/** or prompts/**, which I did not touch, and that would be BLOCKED-ON human per the work order. I ran no sbt command and did not touch the marker.
NEXT GATE: code-reviewer read-only review (`review-report-housekeeping-02.md`), then human ratification and a session restart.

## Factory Engineer Report

Authority matrix: docs/agents.md "Agent authority and ownership matrix" and the path-map rows `.claude/hooks/**`, `.claude/settings.json` and `docs/agents.md` → factory-engineer (phase-01 ratification, R1). Work order: phase-07 housekeeping-02 Part 1, routed by V-H4 (phase-08/decisions.md).
Request: close HK-7 (deny git.exe, aws.exe and python -m awscli in the guard DT and in settings.json; this also closes HK-1), make the P1 force-push cases discriminate again (HK-2), and record HK-3 and HK-4 as known limits.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | `.claude/hooks/**` → factory-engineer; HK-7, HK-1, HK-3, HK-4 |
| .claude/hooks/tests/cases.jsonl | edit | `.claude/hooks/**`; HK-1, HK-2, HK-3, HK-4, HK-7 tests |
| .claude/hooks/tests/run-hook-tests.py | edit | `.claude/hooks/**`; HK-2 direct-test mechanism |
| .claude/settings.json | edit | `.claude/settings.json`; HK-7 deny rules |
| docs/agents.md | edit | `docs/agents.md`; sentences that must change (hook row, harness, known limits, false blocks, Sources) |

### Privilege changes
- No agent's tools, ownership or autonomy widened. No fence, path map or agent file changed.
- Narrowing, for every actor (main thread and all agents): commands that use `git.exe`, `aws.exe` or `python -m awscli` are blocked by the guard (DT) and denied by settings.json. Each was allowed before and is blocked now: HK2-L01 to L21 and HK2-H01 to H03 (all before=0). `bash -c 'git.exe status'` was already blocked (X1) and is now reported as DT.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held; strengthened (launcher row). Pre-existing lexical gap escalated (see below) | guard-dangerous.sh, PreToolUse `Bash` and the other matchers, `onFailure: block`; DT/G1/T1/P1/A1/S1/E1 |
| 2 Test-stop hook | held (unchanged; V1 21/21) | verify-tests-ran.sh on Stop and SubagentStop, `stop_hook_active` check |
| 3 Formatter | held (unchanged; FMT 6/6) | format-scala.sh, PostToolUse Write/Edit/MultiEdit, always exits 0 |
| 4 Secret-read denial | held (unchanged; K1 82/82, K3 27/27) | settings.json `Read(...)` deny rules; guard K1/K2/K3 |
| 5 Terraform apply/destroy denial | held (unchanged; T1 21/21) | settings.json `Bash(terraform apply*)` and related rules; guard T1; terraform MCP X2 |
| 6 Destructive AWS denial | held; strengthened (aws.exe and python -m awscli can no longer bypass A1, S1, E1 and F1) | settings.json `Bash(aws ...)` rules plus the new `Bash(aws.exe *)`, `Bash(*aws.exe *)`, `Bash(*-m awscli*)`; guard DT/A1/S1/E1/F1 |
| 7 Force-push denial | held; P1 is now directly tested (HK2-P01 to P05). Pre-existing glob and brace command-word gap escalated | settings.json `Bash(git push*)` family plus `Bash(git.exe *)`, `Bash(*git.exe *)`; guard DT git-force-push and git-push-delete, P1 |

### Audits
- Collision: 18 unique agent names and 5 unique commands (validator OK). No agent or command was added. Hook matchers are unchanged (PreToolUse `Bash|Write|Edit|MultiEdit|NotebookEdit|Read|Grep|Glob`, `mcp__aws-api__.*`, `mcp__terraform__.*`; PostToolUse `Write|Edit|MultiEdit`; Stop; SubagentStop), with no overlap or shadowing. The new DT row id `windows-or-module-launcher` is unique. The new case ids HK2-* are unique (runner `--check` OK).
- Orphan: all 4 hook scripts exist and are referenced in settings.json. The runner and cases are referenced in docs/agents.md. The new `variant` field is documented in the runner docstring and in docs/agents.md. All 4 MCP servers (aws-api, aws-docs, github, terraform) are defined in .mcp.json and documented. Nothing is undefined or unused.
- One-writer-per-artifact: no path-map or FENCES change. Every path still has exactly one owner, and the R2 shared ledger is unchanged. README.md is modified in the working tree by documentation-engineer (Part 2), not by me.

### Checks
- JSON parse: `jq empty .claude/settings.json` → OK; `jq empty .mcp.json` → OK; `python3 -m json.tool .claude/settings.json` → OK
- Shell syntax: `bash -n` → OK for guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh and validate-agent-files.sh; `shellcheck` on the 4 → exit 0
- Executable bits: format-scala.sh 755, guard-dangerous.sh 755, validate-agent-files.sh 755, verify-tests-ran.sh 755, tests/run-hook-tests.py 755 (cases.jsonl 644)
- Frontmatter: validator OK for all 18 agents (name, description and an explicit tools field each)

### Diff
No self-amendment: .claude/agents/factory-engineer.md is unchanged. Each diff is against the pre-change copies (identical to backup-hk02), because the working tree already held the ratified but uncommitted side wave E changes.

(Orchestrator note: the agent's inline diff excerpts are omitted here. The complete diff of all five files against the pre-change copies is archived as `docs/agent-runs/phase-07/diff-housekeeping-02-factory.patch`. The cases.jsonl summary from the report follows.)

--- .claude/hooks/tests/cases.jsonl (before)
+++ .claude/hooks/tests/cases.jsonl (after)
Lines 16-19 and 150: only the `expect_stderr` value changes, from "P1 force-push" (G-011 to G-014) or "P1" (G-145) to "Class: DT git-force-push: Git force push". The rest of each line is byte-identical.
Appended after line 653: 43 lines. They are byte-identical (cmp) to /tmp/claude-1001/-home-majorandres-scholarchain/54e12a84-30e0-48d3-a8ef-888e8db93190/scratchpad/fe-hk02/new-cases.jsonl, produced by gen_cases.py in the same directory:
- one `// HK2-*: ...` comment line;
- HK2-L01 to L21 and HK2-H01 to H03: class DT, finding HK-7 or HK-1, status closed, before 0, expect 2, expect_stderr "DT windows-or-module-launcher: Windows or module launcher";
- HK2-P01 to P06: class P1, finding HK-2, before 2, expect 2, variant "no-deny-table", expect_stderr "Class: P1 force-push (floor 7)" (P06: "Class: P1 git-push");
- HK2-P07: class N0, variant no-deny-table, expect 0;
- HK2-N01 to N08: class N0, finding HK-7, expect 0;
- HK2-O01 to O03: class DT, finding HK-3 or HK-4, status open, before 0, expect 2.
The inputs are the commands listed under TEST RESULTS. The full appended text is in the scratch file named above, and the orchestrator's patch from the backups contains it verbatim.

### Open questions / escalations
1. Pre-existing lexical gap in floors 1 and 7, found during reproduction and not fixed (outside this order). A glob or brace in the command word hides the program from every rule. Observed exit 0 on both the old and the new guard:
   - `/usr/bin/gi? push --force origin main`
   - `{git,} push --force origin main`
   - `/mnt/c/*/Git/cmd/git.ex? status`
   - `git.{exe,x} status`
   Bash expands these to `git push --force ...` and `git.exe status`. No settings deny rule matches them either, so the default-mode permission prompt is the only backstop. Recommended follow-up: a rule that blocks a command word containing `*`, `?`, `[` or a brace, as X1 does for `$` command words. Its false-block impact needs review first. I did not add these inputs as cases, because they come from my probe, not from the review report or the work order.
2. Other Windows interop launchers (`cmd.exe`, `powershell.exe`, `pwsh.exe`, `wsl.exe`) that run the Windows `aws` or `git` by bare name, as in `cmd.exe /c aws ...`, are not in the launcher row. The `aws` and `git` word rules still apply to their text, but decision F's profile separation may not, because Windows aws uses the Windows profile. I did not probe this. Decide whether to extend the row (for example to any `*.exe` word) or to rely on WSL `[interop] enabled=false`.
3. HK-3 and HK-4 are recorded as open cases (OPEN 3). Confirm, or have them removed so that OPEN returns to 0.
4. The runner variant adds a second kind of child process (the guard's own program, modified in memory). Confirm this mechanism is acceptable for HK-2.
5. The Grep tool was not available in this session, although factory-engineer.md lists Grep. Several documented workarounds point to the Grep tool.

Ratification status: PROPOSED — NOT IN EFFECT
