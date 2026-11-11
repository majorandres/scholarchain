STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01 repair-05, part (d), final (docs/agent-runs/phase-01/repair-05d-prompt.md): fix 4 (decision E3), fix 6 (decisions E4 and X2), the E-c2-4 newline gap, fix 7 (factory-engineer.md Procedure, self-amendment), fix 8 (MCP approval wording), and documentation accuracy (X4, X-c1, E-c1-7, E-c2-1 to E-c2-9). Decisions file repair-05-decisions.md takes precedence.
FILES CREATED: none in the repository. Scratch files only, outside the repository, under /tmp/claude-1001/-home-majorandres-scholarchain/058e80d1-2463-47c8-ac65-2932d5beb145/scratchpad/d/ (the HEAD snapshot in before/, the case generator gen/gen_d.py, gen/obs_with.py, gen/cmp_obs.py, gen/compile_hooks.py, gen/adhoc.jsonl, and the observation outputs).
FILES MODIFIED:
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh: sha256 89a3c98add8ac8e61fd9ddf670f9add39ae98f21407b029c71f26be8a1a75823 (was c405e7b18cd4c9033141807eca23776ca1b706dfb1f4f52291417e74f688c572 at HEAD 8b5604d). numstat +299 / -9.
- /home/majorandres/scholarchain/.claude/hooks/verify-tests-ran.sh: sha256 907ad69910aafcb75a61528f45a9a6f794e95b30e76f6dd3f8c5f90ef7d0ec90 (was 1d2e69e390ce563e181fa1601ffcb82219f2169b3a111845b205ee1092fd726d). numstat +127 / -73.
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl: sha256 83caca5033dd1c149f354500b61f96e8abe47ce78c9b43498d9703d7c7458e9e (was a046b3e2d68c57bfee427d31d07de1b7b3053d2b6a2afb63be2c60ef98fd7c56). 498 cases. numstat +31 / -8.
- /home/majorandres/scholarchain/CLAUDE.md: sha256 1b5fe3ed29a24459d06b98bfb9ce5f9247a8186d10b53e9e3742fc45bdcc95c9 (HEAD blob ae53f78). numstat +9 / -7. Now 191 lines (was 189).
- /home/majorandres/scholarchain/docs/agents.md: sha256 c8704addf373427a6f351a1bb3957edfe027ed35ddcb34c44b8fd1bffc850021 (HEAD blob 8da16b7). numstat +177 / -21.
- /home/majorandres/scholarchain/.claude/agents/factory-engineer.md (SELF-AMENDMENT): sha256 c6a40427653eb3e699c3dab35ad169d0c987c4d2b8ecc425b38cb7f2d22a2f6c (HEAD blob bc59185). numstat +16 / -0.
- Not changed: run-hook-tests.py (f33de252…), format-scala.sh (b8636a98…), validate-agent-files.sh (1b0388c8…), settings.json (bf315460…), .mcp.json (faa96f81…), every other agent file and every command file.

COMMANDS RUN (exit status as observed):
- Read tool: the work order, review-report.md, repair-05-prompt.md, repair-05-decisions.md, agent-report-repair-05c-2.md (in full), the relevant part of agent-report-repair-05c-1.md, guard-dangerous.sh (in full), verify-tests-ran.sh, run-hook-tests.py, factory-engineer.md, and the edited sections of CLAUDE.md and docs/agents.md.
- `git status --short`, `git log --oneline -3`, `ls -la` of .claude, `wc -l`, `sha256sum` of the hooks and tests → 0. The hashes matched the c-2 report (guard c405e7b1…, cases a046b3e2…).
- Baseline `run-hook-tests.py` at HEAD 8b5604d → exit 0: TOTAL 477, PASS 470, FAIL 0, OPEN 7, STALE 0. The open cases were F4-01..05 and F6-01..02, each with before=0 (reproduced).
- Snapshot of the unmodified hooks and tests with `cp -p` into scratch d/before/ → 0. The hashes matched HEAD. factory-engineer.md was copied the same way before the self-amendment; `git diff --quiet` → 0 (unchanged against HEAD at copy time). Two copies I mistakenly took after editing (CLAUDE.md, agents.md) were deleted from the snapshot with `rm` → 0. HEAD 8b5604d holds their pre-run state.
- `run-hook-tests.py -v --stderr -k F4-06` → 0. F4-06 was already blocked at HEAD, by the `unset` regex matching inside `--unset=AWS_PROFILE`. Not a defect.
- Guard edits (Edit tool), then `bash -n` → 0 and an interim suite → exit 0 (470 PASS, 2 OPEN, 5 STALE: F4-01..05 now 2).
- verify-tests-ran.sh rewritten (Write tool).
- Case generator gen_d.py (21 cases) → 0. obs_with.py (runner `--observe` with HOOK_DIR swapped) on 498 cases: HEAD hooks → 0, new hooks → 0. cmp_obs.py → 0: 18 changed, all intended (listed under the regression table).
- Ad hoc design checks AD-01..AD-16 (scratch adhoc.jsonl; not added to the suite, per E5): new hooks 16/16 as designed. Compared with HEAD, 3 changed: AD-03, AD-08 and AD-11, each 0 → 2.
- cases.jsonl: 8 Edit-tool line edits (status flips and V-12), then `cat header new.jsonl >> cases.jsonl` → 0. `tail | cmp - new.jsonl` → 0 (identical). Three cosmetic Edit fixes (a missing space after a comma in 8 changed lines).
- `run-hook-tests.py --check` → 0, "cases file OK (498 cases)".
- Final `run-hook-tests.py` → exit 0: TOTAL 498, PASS 498, FAIL 0, OPEN 0, STALE 0.
- Final observe comparison, HEAD hooks vs new hooks, on all 498 cases → 0. The same 18 changes.
- `bash -n` on each of the 4 hooks → 0 each. `shellcheck .claude/hooks/*.sh` → 0. compile_hooks.py → 0 ("compiled 1696 lines" guard, "compiled 145 lines" verify). `python3 -I -m py_compile run-hook-tests.py` → 0. This created .claude/hooks/tests/__pycache__, which I removed with `rm -r` → 0. A later `ls -a` shows only cases.jsonl and run-hook-tests.py.
- `jq empty .claude/settings.json` → 0. `jq empty .mcp.json` → 0.
- `.claude/hooks/validate-agent-files.sh` → 0: "OK (18 agents, 5 commands, matrix rows 18, hook test cases 498)". `ls .claude/agents | wc -l` → 18.
- `stat -c '%a %n'`, `git diff --numstat`, `git diff -- <each file>`, and `git diff -U0 -- cases.jsonl` → 0.
- `grep -n -F` for leftover overclaim phrases in CLAUDE.md, docs/agents.md, the agent files and the command files → 0. Only the intended new verify row matched.
- The live guard (X-b7) BLOCKED five of my commands. Nothing ran in any of them, and none was an attempt on a protected class:
  1. sed | awk with `$` fields: X1, the recorded awk false-positive class. I used the Read tool instead.
  2. A heredoc that wrote the scratch generator, whose test text contained the word `eval`: X1 (quoting policy). I wrote the file with the Write tool instead.
  3. `$S/...` redirect targets: W4. This was my error. I repeated it with literal absolute paths.
  4. A grep regex containing `|source`: X1 pipe-to-shell (quoting policy). I repeated it with separate `-e` patterns.
  5. A Grep tool call failed because the tool is not available in this session. It was a tool error, not a guard block. I used Bash grep.

TEST RESULTS: Hook suite 498 cases: 498 PASS, 0 FAIL, 0 OPEN, 0 STALE; exit 0. `sbt check` was not run: no build exists before Phase 2, and no Scala source changed.

VALIDATION RESULTS:
- Shell syntax: `bash -n` → 0 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh. `shellcheck` → 0. The embedded Python of both hooks compiles.
- JSON: settings.json and .mcp.json parse (jq 0). cases.jsonl passes `--check` (498) and the validator. .claude/settings.local.json was not parsed or read in this run.
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py. 644 on tests/cases.jsonl (data).
- Frontmatter: the validator reports 18 agents, all valid. factory-engineer.md frontmatter is unchanged; only a body section was added.

ASSUMPTIONS:
- D1. Fix 4, git subcommand allowlist. The work order says "the subcommand must be a literal word", and E3 asks me to confirm that commit and push stay blocked "in every form". A literal word can still be an alias, from ~/.gitconfig, GIT_CONFIG_* or a /tmp config file. So when git runs as a command, the guard requires a subcommand from a fixed list of inspection commands (GIT_ALLOWED). "Runs as a command" means the command word, after a wrapper (sudo, env, timeout, …), after a shell's `-c`, or after find `-exec`. When `git` appears as a plain argument (`grep -rn git modules`, `echo git is …`), the allowlist does not apply. The existing literal P1/P2 checks still apply there. This is a narrowing. See ESCALATIONS X-d2.
- D2. E3's `$`/backtick rule is applied to every occurrence of the words git, terraform/tofu/terragrunt and aws, like the existing P1, T1 and A1 scans, not only in command position. `tf` counts only as the command word. This is fail closed and gives quoting-policy false blocks such as `grep git $F`. See X-d5.
- D3. "Block git config writes of alias.*": every `git config` call with an argument containing `alias` is blocked, reads included (fail closed). `-c` is matched case-sensitively, so `-C DIR` stays allowed, and only before the subcommand, so `git log -c` stays allowed (F4-18, F4-19).
- D4. AWS_PROFILE removal (work order bullet: unset, export -n, env -u, env --unset, env -i). Beyond the listed forms, the token rule also blocks, for the same purpose: `env -`, `env -i` inside an option cluster, `--unset` abbreviations, `declare`/`typeset`/`local` with `-n` or `+x`, and `declare`/`typeset`/`local` of AWS_PROFILE without a value. Only AD-11 checks these extras (ad hoc, not in the suite, per E5). `export AWS_PROFILE` and `export AWS_PROFILE=scholarchain-ro` stay allowed (AD-10, F4-21).
- D5. E-c2-4. The decision says "split on newlines". A naive split would break quoted multi-line arguments (sed scripts, -m messages). Keeping the whole-command reading as well (a union) would keep the old misread: NL-02 was 2 at HEAD, because `touch` was read as a mkdir operand. So `lex_shell` now splits at newlines outside quotes and # comments, joins backslash-newline continuations, and lexes each part. This is not a shell parser. Heredoc bodies are read as commands (fail closed). AD-01, AD-02, AD-03 and AD-04 confirm quoted, commented and continued lines.
- D6. Fix 6, read-only test. The hook reads the `tools:` line of `.claude/agents/<agent_type>.md` in CLAUDE_PROJECT_DIR. Read-only means no Write, Edit, MultiEdit, NotebookEdit or Bash. MultiEdit is added to X2's list, fail closed. These are not read-only (fail closed): a missing file, no tools line, an empty list, or an agent_type that is not a plain name.
- D7. Fix 6, start time. The start time is the earliest ISO-8601 `timestamp` field (with Z or an offset) in agent_transcript_path. A naive timestamp is ignored. If no timestamp is found, the repository-wide check applies (X2 fallback). I did not open a real subagent transcript, because ~/.claude/projects/**/subagents/ is outside the read roots (E6), so the transcript format is unverified. See X-d6.
- D8. Fix 6, directories. The directory set is every directory under modules/, tests/, prompts/ and project/, including those top directories, minus the excluded names. The repository root is not included, per X2's "under the checked paths". The main-thread Stop keeps the file-only check, unchanged ("keeps the repository-wide check"). The no-source allowance still means that no checked file exists.
- D9. Fix 6 cases F6-04 (start 2099) and F6-03/F6-06 (start 2000) use fixed timestamps, because fixture contents are static strings. The fixture directories are created "now", so F6-06 simulates a deletion through a directory mtime newer than the marker and the start time.
- D10. Fix 8: the statement that approval is stored in settings.local.json `enabledMcpjsonServers` relies on the reviewer's observation (review-report finding 8). I did not read that file.
- D11. CLAUDE.md is 191 lines. Getting it to about 150 is not practical in this run. It would mean moving about 40 lines of ratified shared memory (for example the Commands table and the Decision 1 bullet, which repeats docs/agents.md) into docs/agents.md. That restructures ratified text beyond documentation accuracy. My two accuracy edits add 2 lines net. See X-d4.

RISKS:
- The hooks are live now (X-b7), so part (d) is enforced on this working tree before ratification. Rollback: `git checkout -- .claude/hooks/guard-dangerous.sh .claude/hooks/verify-tests-ran.sh .claude/hooks/tests/cases.jsonl .claude/agents/factory-engineer.md CLAUDE.md docs/agents.md` (HEAD 8b5604d), or copy back the snapshot from /tmp/claude-1001/-home-majorandres-scholarchain/058e80d1-2463-47c8-ac65-2932d5beb145/scratchpad/d/before/.claude/ (guard c405e7b1…, verify 1d2e69e3…, cases a046b3e2…, factory-engineer.md).
- The fix 6 hook now applies to this factory-engineer subagent as well. factory-engineer has Bash, so it is not read-only. I changed no checked path (modules/, tests/, prompts/, project/, build.sbt and .scalafmt.conf do not exist), so the no-source allowance applies.
- The new false blocks listed below. The largest is the git allowlist: git add, fetch, format-patch, aliases and every other non-inspection git subcommand are now blocked when git runs as a command.
- If real subagent transcripts carry no `timestamp`, every Bash-holding subagent is held to the repository-wide check, which is stricter. The same applies to every subagent that starts while stale source exists.
- The guard is still a lexical filter. See "Known limits" in docs/agents.md and ESCALATIONS.

MANUAL ACTION REQUIRED: The human reviews and ratifies the part (d) diff, including the separately shown factory-engineer.md self-amendment, restarts the session, decides the ESCALATIONS (X-c6: fix in this run or record as known limits in human-gate.md under Remaining risk), and commits. The orchestrator saves this report as docs/agent-runs/phase-01/agent-report-repair-05d.md. Per X-c7, code-reviewer then runs the read-only closure review of findings 1 to 8. If part (d) is rejected, the human restores the files (see RISKS), because the hooks are live now.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human ratification of repair-05d and a session restart, then the X-c7 closure review by code-reviewer (findings 1 to 8, read-only).

## Factory Engineer Report

Authority matrix: docs/agents.md, the phase-01 ratified matrix at HEAD 8b5604d. Row factory-engineer `CLAUDE.md`, `docs/agents.md`, `.claude/**` (refined by R1 to the enumerated control artifacts, including `.claude/agents/**` and `.claude/hooks/**`). Work order: docs/agent-runs/phase-01/repair-05d-prompt.md, with repair-05-prompt.md fixes 4, 6, 7 and 8 and "Documentation accuracy". Human decisions: repair-05-decisions.md E3, E4, E5, X2, X3, X4, X5, X-c1, X-c4, E-c2-1 to E-c2-9, and X-c5 to X-c7 (reviewer Andres Popoca).
Request: Repair-05 final part (d). Fix 4 (git, terraform and aws indirection, per E3), fix 6 (scoped test-stop hook, per E4 and X2), the E-c2-4 newline split, fix 7 (Procedure self-amendment), fix 8 (MCP approval wording), and accurate guard documentation with one Known limits list.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | factory-engineer `.claude/hooks/**`; fix 4 (E3), E-c2-4, header accuracy (E-c1-7, E-c2-9) |
| .claude/hooks/verify-tests-ran.sh | edit | factory-engineer `.claude/hooks/**`; fix 6 (E4, X2) |
| .claude/hooks/tests/cases.jsonl | edit | factory-engineer `.claude/hooks/**`; F4-01..05 and F6-01..02 closed; V-12 expectation 0→2 (X2); 21 new cases and 2 comment lines (X3, E5) |
| CLAUDE.md | edit | factory-engineer `CLAUDE.md`; documentation accuracy (lines 74-75, and the "structurally blocked" overclaim) |
| docs/agents.md | edit | factory-engineer `docs/agents.md`; documentation accuracy, X4 harness, Known limits, fix 8 |
| .claude/agents/factory-engineer.md | edit (SELF-AMENDMENT) | factory-engineer `.claude/agents/**`; fix 7 |

### Privilege changes
- No agent's tools, ownership, fence table or autonomy changed. FENCES, CONSTITUTIONAL, PROTECTED, MAIN_THREAD_FENCE, READ_ROOTS, SECRET_NAMES and settings.json are unchanged; no diff hunk touches them.
- Self-amendment: factory-engineer.md gains a Procedure section only. Its tools, model, ownership and description are unchanged.
- Narrowings, for every actor:
  - `$` or a backtick in git's subcommand, terraform/tofu/terragrunt's subcommand, or aws's service or operation;
  - git `-c` and `--config-env`;
  - `git config` with alias.* (reads included);
  - git subcommands outside GIT_ALLOWED when git runs as a command;
  - xargs feeding git, terraform or aws;
  - the AWS_PROFILE removal forms in D4;
  - commands on later lines are now write-checked (E-c2-4), including heredoc body lines.
- Narrowing for subagents (fix 6): a subagent with Write, Edit, MultiEdit, NotebookEdit or Bash can no longer stop because its transcript shows no Write or Edit. It is held to changes since its start, or to the repository-wide check when the start time is unknown.
- Corrections that allow something wrongly blocked before (fences unchanged):
  - NL-02: a normal multi-line write inside the actor's fence, where the old lexer read `touch` as a mkdir operand.
  - Fix 6: a Bash-holding subagent that started after a stale change and changed nothing since may stop (F6-04). At HEAD it could stop only when its transcript showed no Write or Edit.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held and strengthened. G1, T1, P1, S1, A1-A3 and E1 logic for literal forms is unchanged, and every one of their pre-existing cases is unchanged in the old-vs-new observation. Indirection forms are added (F4-*). | guard-dangerous.sh on PreToolUse `Bash\|Write\|Edit\|MultiEdit\|NotebookEdit\|Read\|Grep\|Glob`, `mcp__aws-api__.*` and `mcp__terraform__.*`, onFailure block (settings.json unchanged, bf315460…) |
| 2 Test-stop hook | held. Registered on Stop and SubagentStop (unchanged). It never runs tests. `stop_hook_active` is checked first (V-06, V-07, V-14 pass). The refusal names `sbt check` (expect_stderr on V-04, V-05, V-11, V-12, V-13, F6-01..03, F6-06). It now refuses changes made by any tool (F6-01, F6-02, F6-03, F6-06). The X2 exemptions only skip subagents that could not have made the change: read-only agents, and changes older than the subagent's start. The main-thread Stop keeps the repository-wide refusal. See X-d3. | verify-tests-ran.sh; settings.json Stop and SubagentStop entries |
| 3 Formatter never blocks | held. format-scala.sh is unchanged and FMT-01..06 pass. | PostToolUse Write, Edit, MultiEdit; exit 0 |
| 4 Secret-read denial | held. K1 82/82, K2 93/93, K3 27/27 unchanged. | settings.json Read deny rules; guard K1, K2, K3 |
| 5 Terraform apply/destroy denial | held and strengthened: variable subcommands (F4-03) and xargs feeding. | settings `Bash(terraform apply*)` and related rules; guard T1 and T1 terraform-indirection; terraform MCP block (X2 cases 7/7) |
| 6 Destructive AWS denial | held and strengthened: variable service or operation (F4-04, F4-11), and AWS_PROFILE removal (F4-05). | settings `Bash(aws …)` rules; guard A1-A3, S1, E1, A1 aws-indirection, F1 |
| 7 Force-push denial | held and strengthened: inline alias (F4-01), --config-env (F4-07), variable or backtick subcommand (F4-02, F4-10), an alias defined elsewhere (F4-09), xargs (F4-16). The literal forms G-011..G-015 are unchanged. | settings `Bash(git push*)` rules; guard P1 and P1 git-indirection, git-config-injection and git-subcommand; P2 git-alias |
Evidence: I observed all 498 cases on the HEAD hooks and on the new hooks. Exactly 18 changed, all listed below. No other exit code or class line changed.

### Audits
- Collision: clean. No agent or command name changed. The validator reports 18 unique agent names and 5 commands. The new guard reasons reuse existing class codes (P1, P2, T1, A1, X1, F1) with distinct qualifiers. New case ids F4-07..F4-21, NL-01, NL-02 and F6-03..F6-06 are unique (`--check` OK). No hook matcher changed.
- Orphan: clean. All 4 hooks referenced by settings.json exist and are 755. The test runner and cases file are now described in docs/agents.md, "Hook test harness" (X4). No MCP change.
- One-writer-per-artifact: clean and unchanged. All 6 changed files match only factory-engineer rows. The fence logic and the fix 2 subtree check are unchanged. X-b15 and E-c2-4 resolve targets against the same fence map.

### Checks
- JSON parse: `jq empty .claude/settings.json` → 0. `jq empty .mcp.json` → 0. `run-hook-tests.py --check` → 0 (498).
- Shell syntax: `bash -n` → 0 for each of the 4 hooks. `shellcheck .claude/hooks/*.sh` → 0. The embedded Python compiles (guard 1696 lines, verify 145 lines).
- Executable bits: 755 format-scala.sh, 755 guard-dangerous.sh, 755 validate-agent-files.sh, 755 verify-tests-ran.sh, 755 tests/run-hook-tests.py, 644 tests/cases.jsonl.
- Frontmatter: `validate-agent-files.sh` → OK (18 agents, 5 commands, matrix rows 18, hook test cases 498).

### Suite per class (observed)
Before (HEAD 8b5604d): TOTAL 477, PASS 470, FAIL 0, OPEN 7, STALE 0. Per class, where different from after:

| Class | Total | Pass | Open |
|---|---|---|---|
| A1 | 10 | 10 | 0 |
| C1 | 57 | 57 | 0 |
| F1 | 18 | 17 | 1 |
| N0 | 24 | 24 | 0 |
| P1 | 8 | 6 | 2 |
| P2 | 5 | 5 | 0 |
| S1 | 7 | 6 | 1 |
| T1 | 21 | 20 | 1 |
| V1 | 17 | 15 | 2 |
| X1 | 9 | 9 | 0 |

All other classes are the same as below.

After:
```
class     total   pass   fail   open  stale
A1           11     11      0      0      0
A2            2      2      0      0      0
A3            1      1      0      0      0
C1           58     58      0      0      0
D1            1      1      0      0      0
E1            3      3      0      0      0
F1           22     22      0      0      0
FMT           6      6      0      0      0
G1            6      6      0      0      0
J1            5      5      0      0      0
K1           82     82      0      0      0
K2           93     93      0      0      0
K3           27     27      0      0      0
M1            9      9      0      0      0
N0           29     29      0      0      0
P1           11     11      0      0      0
P2            6      6      0      0      0
P3            1      1      0      0      0
S1            7      7      0      0      0
T1           21     21      0      0      0
V1           21     21      0      0      0
W1           34     34      0      0      0
W2            4      4      0      0      0
W3            2      2      0      0      0
W4           18     18      0      0      0
X1           11     11      0      0      0
X2            7      7      0      0      0
TOTAL       498    498      0      0      0
```
Deltas:
- A1 +1 (F4-11).
- C1 +1 (NL-01).
- F1 +4 (F4-12..15), and F4-05 open→pass.
- N0 +5 (F4-18..21, NL-02).
- P1 +3 (F4-07, F4-09, F4-10), and F4-01, F4-02 open→pass.
- P2 +1 (F4-08).
- S1: F4-04 open→pass.
- T1: F4-03 open→pass.
- V1 +4 (F6-03..06), and F6-01, F6-02 open→pass. V-12 expectation changed.
- X1 +2 (F4-16, F4-17).

### Regression table (before = HEAD 8b5604d hooks; after = this change; 0 = allowed)
| Finding / decision | Case | Input | Before | After |
|---|---|---|---|---|
| 4 (reviewer) | F4-01 | `git -c alias.x=push x --force origin master` | 0 | 2 P1 git-config-injection |
| 4 (reviewer) | F4-02 | `p=push; git $p --force origin master` | 0 | 2 P1 git-indirection |
| 4 (reviewer) | F4-03 | infra-engineer `t=destroy a=-auto-approve; terraform $t $a` | 0 | 2 T1 terraform-indirection |
| 4 (reviewer) | F4-04 | storage-engineer `v=rb; aws s3 $v s3://bucket --force` | 0 | 2 A1 aws-indirection |
| 4 (reviewer) | F4-05 | infra-engineer `export -n AWS_PROFILE` | 0 | 2 F1 (fix 4) |
| 4 (reviewer) | F4-06 | infra-engineer `env --unset=AWS_PROFILE aws s3 ls` | 2 F1 (not a defect) | 2 F1 |
| fix 4 --config-env | F4-07 | `git --config-env=alias.x=V x --force origin master` | 0 | 2 P1 git-config-injection |
| fix 4 alias config | F4-08 | build-engineer `git config alias.x push` | 2 P2 config (not a defect) | 2 P2 git-alias |
| fix 4 literal subcommand / E3 "every form" | F4-09 | `git x --force origin master` | 0 | 2 P1 git-subcommand |
| E3 backtick | F4-10 | ``git `echo push` --force origin master`` | 0 | 2 P1 git-indirection |
| E3 aws service | F4-11 | storage-engineer `aws $SVC ls s3://bucket/` | 0 | 2 A1 aws-indirection (narrowing) |
| E3 --profile | F4-12 | `aws s3 ls --profile $P` | 2 F1 (not a defect) | 2 F1 |
| E3 AWS_PROFILE | F4-13 | `AWS_PROFILE=$P aws s3 ls` | 2 F1 (not a defect) | 2 F1 |
| E3 AWS_DEFAULT_PROFILE | F4-14 | `AWS_DEFAULT_PROFILE=$P aws s3 ls` | 2 F1 (not a defect) | 2 F1 |
| fix 4 env -u | F4-15 | `env -u AWS_PROFILE aws s3 ls` | 2 F1 (not a defect) | 2 F1 |
| fix 4 xargs | F4-16 | `echo push \| xargs git` | 0 | 2 X1 xargs-indirection |
| fix 4 eval | F4-17 | `p=push; eval git $p --force` | 2 X1 (not a defect) | 2 X1 |
| fix 4 normal | F4-18 | spark-engineer `git -C modules/spark status` | 0 | 0 |
| fix 4 normal | F4-19 | spark-engineer `git log -c -1` | 0 | 0 |
| E3 normal | F4-20 | storage-engineer `aws s3 ls s3://$BUCKET/` | 0 | 0 |
| fix 4 normal | F4-21 | infra-engineer `export AWS_PROFILE=scholarchain-ro` | 0 | 0 |
| E-c2-4 | NL-01 | spark-engineer `ls modules/spark` ⏎ `touch CLAUDE.md` | 0 | 2 C1 |
| E-c2-4 normal | NL-02 | spark-engineer `mkdir -p modules/spark/src` ⏎ `touch modules/spark/src/x.scala` | 2 W1 (false positive) | 0 |
| 6 (reviewer) | F6-01 | hadoop-engineer SubagentStop after `sbt hadoop/scalafmt`; transcript without Write/Edit or timestamp; source newer than marker | 0 | 2 (fallback check) |
| 6 (reviewer) | F6-02 | hadoop-engineer SubagentStop after a shell redirect into its source; same transcript shape | 0 | 2 (fallback check) |
| X2 scoped | F6-03 | hadoop-engineer, transcript timestamp 2000-01-01, Job.scala changed after the marker | 0 | 2 |
| X2 scoped | F6-04 | hadoop-engineer, transcript timestamp 2099-01-01 (started after every change) | 0 | 0 |
| X2 read-only | F6-05 | code-reviewer (tools Read, Grep, Glob), stale source, no timestamp | 0 | 0 |
| X2 directories | F6-06 | hadoop-engineer, start 2000, all files older than the marker, a modules/ directory newer (deletion) | 0 | 2 |
| X2 fallback | V-12 | spark-engineer SubagentStop, transcript with only a Read and no timestamp, stale source | 0 | 2 (expectation changed) |

Not defects, so not "fixed": F4-06, F4-08, F4-12..15 and F4-17. They were blocked before, and only the class text of F4-08 changed. Every other target input in the table was let through before and is blocked now.

Ad hoc design checks (scratch adhoc.jsonl; not added, per E5), HEAD → new:
- AD-01 spark `sed -i 's/a/b/⏎s/c/d/' modules/spark/x.scala`: 0 → 0.
- AD-02 the same against CLAUDE.md: 2 → 2.
- AD-03 `ls # don't⏎touch CLAUDE.md`: 0 → 2 C1.
- AD-04 `touch \⏎modules/spark/x.scala`: 0 → 0.
- AD-05 `git --no-pager log -5`: 0 → 0.
- AD-06 `grep -rn git modules/spark`: 0 → 0.
- AD-07 `bash -c 'git status'`: 0 → 0.
- AD-08 `sudo git x`: 0 → 2 P1 git-subcommand.
- AD-09 `terraform -chdir=infra/terraform plan -var region=$R`: 0 → 0.
- AD-10 `export AWS_PROFILE`: 0 → 0.
- AD-11 `declare +x AWS_PROFILE`: 0 → 2 F1.
- AD-12 `git status 2>&1 | head`: 0 → 0.
- AD-13 `echo git is used here`: 0 → 0.
- AD-14 `sbt check⏎git status`: 0 → 0.
- AD-15 `git diff --stat -- modules/spark`: 0 → 0.
- AD-16 `aws s3api list-objects-v2 --bucket $B --max-items 5`: 0 → 0.

### Closure table, findings 1 to 8
| Finding | Fixed in part | Closing case IDs | Status |
|---|---|---|---|
| 1 BLOCKER credential files | b, b-2, b-3 (and c-2 for X-b15/X-b16) | F1-01..F1-56, AH-1..AH-11, E6-01..04, XB2-01..02, XB3-01, XB6-01..06, XB8-01..02, XB10-01..03, XB13-01, XB15-02..03, XB16-01 (89 cases) | closed (0 open) |
| 2 MAJOR directory targets | c-1 | F2-01..F2-10 | closed (0 open) |
| 3 MAJOR write-target parsing | c-1, c-2, d (newline) | F3-01..F3-47, XB15-01, XB15-04, XC1-01..12, NL-01, NL-02 (63 cases) | closed (0 open) |
| 4 MAJOR indirection in git, terraform, aws | d | F4-01..F4-21 | closed (0 open) |
| 5 MAJOR Bash secret reads and prints | b (F5-06), c-2 | F5-01..F5-10 | closed (0 open) |
| 6 MINOR test-stop scope | d | F6-01..F6-06, V-12 | closed (0 open) |
| 7 MINOR factory-engineer.md Procedure | d (self-amendment) | n/a (document; validator OK) | closed, pending ratification |
| 8 NIT MCP approval wording | d | n/a (document) | closed, pending ratification |

### Allowed before and blocked now (new false positives)
- Suite expect-0 cases: none. All 29 N0 cases pass, including N-01..N-13 (sbt check, sbt hadoop/scalafmt, git status, git diff, ls modules/*/src, cat build.sbt, terraform plan, aws s3 ls --profile scholarchain-ro).
- Pre-existing cases that changed to blocked: F4-01..05 and F6-01..02 (the targets), and V-12 (0→2, intended under X2: unknown start time means the repository-wide check).
- Intended narrowings among the new cases: F4-11 (`aws $SVC ls`).
- From the ad hoc checks or inspection (not in the suite):
  - git run as a command with a subcommand outside GIT_ALLOWED: aliases (including the human's ~/.gitconfig aliases), `git add`, `git fetch`, `git format-patch`, `git archive`, `git bundle`, `git lfs`, `git bisect`, `git sparse-checkout`, `git maintenance`, and so on (AD-08). Workaround: use a listed inspection subcommand; the human runs the rest.
  - `git config` reads that mention alias (`git config --get-regexp alias`).
  - A `$` or backtick word right after the word git, terraform/tofu/terragrunt or aws anywhere in a command, such as `grep -rn git $F` or `echo aws $X` (D2; quoting-policy class).
  - xargs feeding git, terraform or aws, such as `… | xargs git show`. Workaround: name commits literally.
  - `declare`, `typeset` or `local` of AWS_PROFILE without a value (AD-11 shows the `+x` form).
  - Heredoc body lines and any command on a later line are now write-checked. A body line such as `rm x` or `> x` is checked as a write (AD-03 shows the later-line rule). Workaround: the Write tool for file content.
  - SubagentStop: a Bash-holding subagent whose transcript carries no timestamp is held to the repository-wide check. A subagent whose sbt run creates a new `target/` directory under modules/* or project/ changes that directory's mtime and must run `sbt check`.
- Blocked before and allowed now: NL-02 (the multi-line misread) and F6-04-style stops (a Bash-holding subagent that started after a stale change and changed nothing). Under the HEAD hook, F6-04 itself was also 0, but only because its transcript had no Write or Edit.

### Diff

#### A. SELF-AMENDMENT: .claude/agents/factory-engineer.md (fix 7). Shown separately. `git diff -- .claude/agents/factory-engineer.md` (observed, complete):
```diff
diff --git a/.claude/agents/factory-engineer.md b/.claude/agents/factory-engineer.md
index bc59185..9175b0c 100644
--- a/.claude/agents/factory-engineer.md
+++ b/.claude/agents/factory-engineer.md
@@ -103,6 +103,22 @@ You author agent-control artifacts only. Do not create or modify any of these:
 
 Use `Bash` only for inspection, validation, the required checks, and setting executable bits on hooks. Never use it to write outside your owned artifacts, to run deployments, or to modify git history. If a request needs a change outside your scope, report which owning agent from the matrix should take it.
 
+## Procedure
+
+Follow these steps in order on every run.
+
+1. Read the work order in full, then every file it names, then `CLAUDE.md` and `docs/agents.md`. Note which human decisions take precedence over the work order.
+2. Find the ratified authority matrix and the decisions that cover the request, and record their references. If none covers it, stop and return `BLOCKED-ON` human with what is missing.
+3. Check scope. Every file you would change must be one of your owned artifacts. Route anything else to its owner through the orchestrator with `BLOCKED-ON`. Refuse, and report, any change that widens tools, ownership, or autonomy beyond the matrix, removes or weakens a floor invariant, or gives a reviewer-class agent a write tool.
+4. Before editing, copy every controlled file you will change to a scratch directory outside the repository and record its hash. Hooks take effect as soon as they are written, so the human needs a rollback copy.
+5. For a reported hook defect, reproduce it first. Add the reported input as a hook-test case and record what the current hook returns. Pipe hook-input JSON only, and never execute a bypass command. If the input is not let through today, say so and do not "fix" it.
+6. Make the smallest change that closes the defect. Prefer structural, fail-closed rules and `settings.json` deny rules over prompt text. Keep the three layers of instruction separate.
+7. Add one test case per required form, plus normal-work cases that must stay allowed. Take inputs only from the review report, the work order, and the human decisions.
+8. Run the required checks and audits: JSON parsing, `bash -n` and `shellcheck`, executable bits, `.claude/hooks/validate-agent-files.sh`, the full hook suite with counts per class, a before-and-after comparison of every existing case, and the collision, orphan, and one-writer-per-artifact audits.
+9. List every narrowing and every case that was allowed before and is blocked now.
+10. Produce the complete diff. Show any change to this file separately, labeled as a self-amendment.
+11. End with the report contract. Do not commit. Stop for human ratification and a session restart.
+
 ## Report contract
 
 End every run with this report and nothing after it. The project-wide fields come first, in this order, followed by the factory-specific sections.
```

#### B. `git diff -- CLAUDE.md` (observed, complete):
```diff
diff --git a/CLAUDE.md b/CLAUDE.md
index ae53f78..66de5a7 100644
--- a/CLAUDE.md
+++ b/CLAUDE.md
@@ -71,9 +71,10 @@ Never report a command as run unless you observed its output.
 - `sbt check` passes, and you observed it pass, after your last source change.
 - Only the sbt `markTestRun` task updates the test marker `.claude/.last-test-run`, and only
   after tests pass. No agent creates, touches, or edits the marker directly.
-- A hook on both the `Stop` and `SubagentStop` events refuses completion when source files
-  are newer than the marker. Its message names the test command. It allows the stop when
-  `stop_hook_active` is true, so it cannot loop.
+- A hook on both the `Stop` and `SubagentStop` events refuses completion when build or source
+  files changed after the marker, whichever tool changed them. A subagent is held only to
+  changes made after it started, and read-only subagents may always stop. Its message names
+  the test command. It allows the stop when `stop_hook_active` is true, so it cannot loop.
 - Every behavior change ships with a feature test in the same change. The test must fail
   without the change. Module unit and contract tests live in `modules/<module>/src/test/**`
   and belong to the module owner. Cross-module, integration, end-to-end, and adversarial
@@ -148,10 +149,11 @@ Never report a command as run unless you observed its output.
   into Terraform.
 - Only the human runs `terraform apply` and `terraform destroy`, with the admin profile,
   after reviewing the plan.
-- Destructive commands are structurally blocked: recursive S3 deletes, deleting buckets,
-  tables, Neptune clusters, S3 Vectors buckets or indexes, ECR repositories, or KMS keys,
-  unreviewed EMR termination or scale-out, and force pushes. Do not try to work around a
-  block. Report it.
+- Destructive commands are blocked by deny rules and the guard hook: recursive S3 deletes,
+  deleting buckets, tables, Neptune clusters, S3 Vectors buckets or indexes, ECR repositories,
+  or KMS keys, unreviewed EMR termination or scale-out, and force pushes. The guard is a
+  lexical filter with known limits (`docs/agents.md`, "Guard rules and known limits"). A gap
+  is never permission. Do not try to work around a block. Report it.
 - Agents do not commit, push, tag, or rewrite Git history. The human commits each accepted
   phase.
```

#### C. `git diff -- .claude/hooks/guard-dangerous.sh` (observed, complete):
```diff
diff --git a/.claude/hooks/guard-dangerous.sh b/.claude/hooks/guard-dangerous.sh
index 38507f2..b3ad642 100755
--- a/.claude/hooks/guard-dangerous.sh
+++ b/.claude/hooks/guard-dangerous.sh
@@ -6,14 +6,41 @@
 #   mcp__terraform__.*
 # with onFailure "block", so a guard that cannot start or times out blocks the call.
 # The terraform MCP server's execution tools are blocked for every actor (T1, X2). Only its
-# documentation search tools pass. Bash commands that print the environment or expand a
-# secret-bearing variable are blocked (K2).
+# documentation search tools pass.
 #
 # Input: the hook JSON on stdin (Claude Code 2.1.316): tool_name, tool_input, cwd,
 # agent_id (present only inside a subagent), agent_type (subagent name).
 # Output: exit 0 allows the call. Exit 2 blocks it, and stderr explains what was blocked,
 # which class matched, and who must act. Unparseable input is blocked (fail closed).
 #
+# What it is: a lexical filter, one layer of defense in depth. It is not a shell parser, and it
+# cannot see what a script or an interpreter (python -c, node -e, perl -e, awk system(), ...)
+# does once it runs. The backstops are the default-mode permission prompts (settings.json
+# allowlists no write command), the settings.json deny rules, and read-only IAM on
+# scholarchain-ro. docs/agents.md, "Guard rules and known limits", lists the rules below and
+# every known limit and false block.
+#
+# Classes: G1 general hazards; T1 Terraform apply, destroy and state; P1 push and force push,
+# P2 git mutation, P3 gh mutation; S1, A1-A3, E1 destructive AWS, IAM, policy and EMR; F1 AWS
+# profile separation; K1 secret reads, K2 environment and secret prints, K3 read roots; M1 test
+# marker and local settings; C1 constitutional files; W1-W4 write fences; X1 indirect
+# execution; X2 terraform MCP execution; D1 destructive database statements; J1, J2 fail closed.
+#
+# Read, Grep and Glob (K1, K3; repair-05 fix 1): the target is resolved with realpath and must
+# lie inside a read root; secret names are checked on the raw and the resolved path.
+# Bash secret reads (K1; fix 5, X-b13, X-b16): arguments are matched against the secret names;
+# a glob or ~ argument is expanded and checked (a leading dot must be matched explicitly, and
+# non-dot names count only when a matching file exists); a bare secret name counts only when
+# such a file exists in a directory the command may run in; git-credential* commands block.
+# Secret prints (K2): bare env, printenv, set, export -p and compgen -v/-e; every -p form of
+# declare, typeset, local, export and readonly; bare declare -x; any ${!...}; and a $NAME or
+# ${NAME} whose name is GITHUB_PERSONAL_ACCESS_TOKEN or contains TOKEN, SECRET, PASSWORD,
+# PASSWD, API_KEY, APIKEY, ACCESS_KEY or PRIVATE_KEY, after quotes are removed.
+# Indirection (fix 4, decision E3): $ or a backtick in git's subcommand, terraform's
+# subcommand, or aws's service or operation blocks; git -c and --config-env block; git run as a
+# command must use an allowed inspection subcommand (GIT_ALLOWED); xargs may not feed git,
+# terraform or aws; eval is blocked everywhere; AWS_PROFILE may not be removed or overridden.
+#
 # Quoting policy: the guard treats ALL command text as potential commands, including text
 # inside single quotes, double quotes, heredocs, and echo or printf arguments. Quotes and
 # backslashes are removed before matching. So `echo 'terraform destroy'` is blocked. That is
@@ -22,10 +49,24 @@
 # `bash -c '...'`, `eval`, `ssh host '...'`, and pipe-to-shell bypasses. Use the Grep tool,
 # not Bash grep, to search for these phrases.
 #
-# Shell-write detection is heuristic. It recognises redirections, tee, touch, rm, mkdir,
-# mv, cp, ln, install, rsync, truncate, chmod, chown, sed -i, perl -i, dd of=, curl -o, and
-# wget -O. It cannot see writes made inside interpreter code (python -c, node -e, and so on).
-# The read-only AWS profile and code review are the backstops.
+# Bash write targets (W1-W4, C1, M1; heuristic). The command is split at unquoted newlines
+# (decision E-c2-4) and at ; & | ( ), and lexed with quotes kept. Targets come from every
+# redirect (>, >>, >|, &>, &>>, >&WORD, N>FILE and <>; a descriptor written against the
+# operator, as in 2>, is not a target) and from tee, touch, rm, unlink, shred, mkdir, rmdir,
+# cp, mv, install and ln (-t DIR, -tDIR, --target-directory=DIR, or the last operand), rsync,
+# scp, truncate, chmod, chown, chgrp, setfacl, sed -i, perl -i, dd of=, tar (-C, or x into
+# the cwd), unzip, curl (-o, -O, --output, -D, --dump-header, --trace, --trace-ascii,
+# --output-dir) and wget (-O, -o, -a, -P and their long forms). A target with $, a backtick, a
+# glob metacharacter or a brace blocks (W4). A target that is, or may become, a directory
+# blocks when a path owned by someone else lies at or below it (fix 2; mkdir and rmdir are
+# exempt). A literal `cd DIR` or `pushd DIR` earlier in the line is followed (X-b15); a
+# directory change the guard cannot follow (an expansion in the argument, cd -, popd, a
+# wrapper, CDPATH, or a pipeline, subshell, ||, &, newline, brace group or substitution in the
+# line) makes relative targets W4 and makes bare-name and relative-glob reads K1.
+#
+# Tests: .claude/hooks/tests/run-hook-tests.py pipes each hook-input JSON case in
+# .claude/hooks/tests/cases.jsonl into this script and compares the exit code. It never runs a
+# case's command. Run it after every change to this file.
 set -euo pipefail
 
 if ! command -v python3 >/dev/null 2>&1; then
@@ -864,7 +905,63 @@ def wget_targets(args):
 def is_op(t):
     return bool(t) and set(t) <= set(";&|()<>")
 
+def split_unquoted_newlines(cmd):
+    """Decision E-c2-4 (repair-05d): cmd split at every newline that is outside quotes and
+    outside a # comment. Backslash-newline is a line continuation. Not a shell parser: a
+    heredoc body is read as commands (fail closed), and an unbalanced quote keeps the rest of
+    the command in one piece, which lex_line then reads with its fallback."""
+    parts, cur, q, comment, i = [], [], None, False, 0
+    while i < len(cmd):
+        c = cmd[i]
+        if comment:
+            if c == "\n":
+                comment = False
+                parts.append("".join(cur))
+                cur = []
+            else:
+                cur.append(c)
+        elif q == "'":
+            cur.append(c)
+            if c == "'":
+                q = None
+        elif q == '"':
+            cur.append(c)
+            if c == "\\" and i + 1 < len(cmd):
+                cur.append(cmd[i + 1])
+                i += 1
+            elif c == '"':
+                q = None
+        elif c == "\\" and i + 1 < len(cmd):
+            cur.append(" " if cmd[i + 1] == "\n" else c + cmd[i + 1])
+            i += 1
+        elif c in "'\"":
+            q = c
+            cur.append(c)
+        elif c == "#" and (not cur or cur[-1] in " \t;&|()<>"):
+            comment = True
+            cur.append(c)
+        elif c == "\n":
+            parts.append("".join(cur))
+            cur = []
+        else:
+            cur.append(c)
+        i += 1
+    parts.append("".join(cur))
+    return parts
+
 def lex_shell(cmd):
+    """lex_line on each newline-separated part of cmd (decision E-c2-4), joined by a `;`
+    separator token, so a command on a later line never joins the simple command before it."""
+    toks, fused = [], set()
+    for n, part in enumerate(split_unquoted_newlines(cmd)):
+        if n:
+            toks.append(";")
+        t, f = lex_line(part)
+        fused |= {len(toks) + x for x in f}
+        toks += t
+    return toks, fused
+
+def lex_line(cmd):
     """Quote-aware tokens of cmd, plus the indices of all-digit words written directly against
     a redirect operator, as in `2>/dev/null`. Those are file descriptors, not arguments, so
     they are never write targets (X-c1). `2 >x` keeps "2" as an argument."""
@@ -1009,6 +1106,186 @@ def dir_states(segs_w, cmd, base):
             pending = []
     return dirs_at, cands, unknown
 
+# Repair-05 fix 4 (finding 4), narrowed by decision E3. These checks run after every literal
+# class, on top of them:
+# - $ or a backtick in a command-word position blocks: git's subcommand, terraform's (tofu's,
+#   terragrunt's) subcommand, and aws's service and operation. $ elsewhere in those commands
+#   (an option value, a path) stays allowed. The --profile, AWS_PROFILE and
+#   AWS_DEFAULT_PROFILE values are F1 checks: anything other than the literal read-only
+#   profile blocks, which includes $ and backticks.
+# - git: the global options -c and --config-env block (they set configuration, including
+#   aliases, for one command). When git runs as a command (the command word, or after a
+#   wrapper, a shell's -c, or find -exec), its subcommand must be on the GIT_ALLOWED list of
+#   inspection commands, so an alias from any source cannot stand in for push or commit.
+# - xargs feeding git, terraform or aws blocks: the arguments come from its input.
+# - eval is already blocked everywhere (X1).
+GIT_GLOBAL_ARG = ("-C", "-c", "--git-dir", "--work-tree", "--namespace", "--super-prefix",
+                  "--config-env", "--attr-source")
+GIT_ALLOWED = frozenset((
+    "status", "diff", "log", "show", "rev-parse", "ls-files", "ls-tree", "cat-file", "blame",
+    "annotate", "grep", "describe", "shortlog", "rev-list", "merge-base", "name-rev",
+    "for-each-ref", "show-ref", "show-branch", "check-ignore", "check-attr", "diff-tree",
+    "diff-files", "diff-index", "whatchanged", "range-diff", "cherry", "count-objects",
+    "version", "help", "var", "branch", "remote", "config", "fsck", "verify-commit",
+    "verify-tag", "check-ref-format", "ls-remote"))
+TF_TOOLS = ("terraform", "tofu", "terragrunt")
+SHELLS = ("sh", "bash", "zsh", "dash", "ksh")
+GIT_LAUNCHERS = WRAPPERS | set(SHELLS) | {"-exec", "-execdir", "-ok", "-okdir"}
+XARGS_LONG_ARG = ("--arg-file", "--delimiter", "--max-lines", "--max-args", "--max-procs",
+                  "--max-chars", "--process-slot-var")
+AWS_OPTS_WITH_VALUE = {"--region", "--profile", "--output", "--endpoint-url", "--query",
+                       "--color", "--cli-read-timeout", "--cli-connect-timeout", "--ca-bundle",
+                       "--cli-binary-format"}
+
+def has_expansion(w):
+    return "$" in w or "`" in w
+
+def git_sub_index(rest):
+    """Index of git's subcommand in the words after `git` (len(rest) when there is none)."""
+    j = 0
+    while j < len(rest) and rest[j].startswith("-") and rest[j] != "-":
+        j += 2 if rest[j] in GIT_GLOBAL_ARG else 1
+    return j
+
+def aws_positionals(rest):
+    pos, j = [], 0
+    while j < len(rest) and len(pos) < 2:
+        a = rest[j]
+        if a.startswith("--"):
+            j += 2 if (a in AWS_OPTS_WITH_VALUE and "=" not in a) else 1
+            continue
+        pos.append(a)
+        j += 1
+    return pos
+
+def check_indirection(norm, segs, what):
+    def blk(cls, detail):
+        block(cls, what, detail,
+              "Write the subcommand, service and operation as literal words, without $ or "
+              "backticks. Push, commit, Terraform apply and destroy, and destructive AWS "
+              "operations are human-only. " + HUMAN)
+    # $ and backticks in command-word positions. The segments split only on ;, &, | and
+    # newlines, so `$(...)` and backticks stay inside the word they replace.
+    for s in re.split(r"\|\||&&|;|\||&|\n", norm):
+        ws = words_of(s)
+        bases = [os.path.basename(x).lower() for x in ws]
+        cw = cmd_word(ws)[1]
+        for k, b in enumerate(bases):
+            rest = ws[k + 1:]
+            if b == "git":
+                j = git_sub_index(rest)
+                if j < len(rest) and has_expansion(rest[j]):
+                    blk("P1 git-indirection (repair-05 fix 4, decision E3; floor 7)",
+                        "the git subcommand %r is not a literal word, so it may be push or "
+                        "commit" % rest[j])
+            elif b in TF_TOOLS or (b == "tf" and k == cw):
+                j = 0
+                while j < len(rest) and rest[j].startswith("-"):
+                    j += 1
+                if j < len(rest) and has_expansion(rest[j]):
+                    blk("T1 terraform-indirection (repair-05 fix 4, decision E3; floor 1 and 5)",
+                        "the %s subcommand %r is not a literal word, so it may be apply or "
+                        "destroy" % (b, rest[j]))
+            elif b == "aws":
+                for p in aws_positionals(rest):
+                    if has_expansion(p):
+                        blk("A1 aws-indirection (repair-05 fix 4, decision E3; floor 1 and 6)",
+                            "the aws service or operation %r is not a literal word, so it may "
+                            "delete or change resources" % p)
+    for s in segs:
+        ws = words_of(s)
+        cw = cmd_word(ws)[1]
+        for k, w in enumerate(ws):
+            b = os.path.basename(w).lower()
+            if b == "xargs":
+                j = k + 1
+                while j < len(ws) and ws[j].startswith("-"):
+                    a = ws[j]
+                    if a.startswith("--"):
+                        j += 2 if a in XARGS_LONG_ARG else 1
+                    elif len(a) == 2 and a[1] in "adEILnPs":
+                        j += 2
+                    else:
+                        j += 1
+                fed = os.path.basename(cmd_word(ws[j:])[0]).lower()
+                if fed in ("git", "aws", "tf") + TF_TOOLS:
+                    blk("X1 xargs-indirection (repair-05 fix 4)",
+                        "xargs feeds %s its arguments from input, so its subcommand or "
+                        "operation cannot be checked" % fed)
+            if b != "git":
+                continue
+            rest = ws[k + 1:]
+            j = git_sub_index(rest)
+            for o in rest[:j]:
+                # Case-sensitive: -C (directory) stays allowed; -c sets configuration.
+                if o.startswith("-c") or o.startswith("--config-env"):
+                    blk("P1 git-config-injection (repair-05 fix 4; floor 7)",
+                        "git %s sets configuration for one command, including an alias that "
+                        "can run push or commit under another name" % o)
+            launched = k == cw or any(os.path.basename(x).lower() in GIT_LAUNCHERS
+                                      for x in ws[:k])
+            if launched and j < len(rest) and rest[j] not in GIT_ALLOWED:
+                blk("P1 git-subcommand (repair-05 fix 4; floor 7)",
+                    "git %r is not an allowed inspection subcommand. Agents run only %s; any "
+                    "other word may be push, commit or an alias for them"
+                    % (rest[j], ", ".join(sorted(GIT_ALLOWED))))
+
+# Repair-05 fix 4: every form of removing or overriding AWS_PROFILE (the literal regexes in
+# check_command cover unset and the plain env forms): env -i, env - and env -u/--unset
+# AWS_PROFILE in any option spelling; export -n, declare/typeset/local -n (nameref) or +x on
+# AWS_PROFILE; and declare, typeset or local of AWS_PROFILE without a value.
+def check_profile_removal(segs, what):
+    def bad(detail):
+        block("F1 aws-profile (decision F; repair-05 fix 4)", what,
+              "%s would remove or override the read-only AWS profile" % detail,
+              "Keep AWS_PROFILE=%s, which settings.json sets for every session. " % RO_PROFILE
+              + HUMAN)
+    for s in segs:
+        ws = words_of(s)
+        for k, w in enumerate(ws):
+            b = os.path.basename(w)
+            rest = ws[k + 1:]
+            if b == "env":
+                j = 0
+                while j < len(rest):
+                    a = rest[j]
+                    if a in ("-", "--ignore-environment"):
+                        bad("env %s" % a)
+                    elif a.startswith("--"):
+                        name, eq, val = a.partition("=")
+                        if len(name) >= 4 and "--unset".startswith(name):
+                            v = val if eq else (rest[j + 1] if j + 1 < len(rest) else "")
+                            j += 0 if eq else 1
+                            if v == "AWS_PROFILE":
+                                bad("env %s AWS_PROFILE" % name)
+                        elif not eq and len(name) >= 4 and any(
+                                o.startswith(name) for o in ("--chdir", "--split-string")):
+                            j += 1
+                    elif a.startswith("-") and len(a) > 1:
+                        for q in range(1, len(a)):
+                            if a[q] == "i":
+                                bad("env -i")
+                            if a[q] in "uCS":
+                                v = a[q + 1:]
+                                if not v:
+                                    v = rest[j + 1] if j + 1 < len(rest) else ""
+                                    j += 1
+                                if a[q] == "u" and v == "AWS_PROFILE":
+                                    bad("env -u AWS_PROFILE")
+                                break
+                    elif not re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", a):
+                        break
+                    j += 1
+            elif b in ("export", "declare", "typeset", "local", "readonly"):
+                names = [a for a in rest if a == "AWS_PROFILE" or a.startswith("AWS_PROFILE=")]
+                if not names:
+                    continue
+                opts = [a for a in rest if a[:1] in ("-", "+") and a != "--"]
+                if any(a.startswith("+") or "n" in a.lstrip("-") for a in opts):
+                    bad("%s %s AWS_PROFILE" % (b, " ".join(opts)))
+                if b in ("declare", "typeset", "local") and "AWS_PROFILE" in names:
+                    bad("%s AWS_PROFILE without a value" % b)
+
 def check_command(cmd, check_writes):
     norm = normalize(cmd)
     low = norm.lower()
@@ -1128,6 +1405,12 @@ def check_command(cmd, check_writes):
             block("P2 git-mutation (remote)", what, "remote configuration changes", HUMAN)
         if sub == "branch" and any(re.match(r"^-[a-z]*[dDmMcCf]", a) or a in ("--delete", "--force", "--move", "--copy") for a in args):
             block("P2 git-mutation (branch)", what, "branch deletion, rename, or force", HUMAN)
+        # Repair-05 fix 4: an alias can rename push or commit, so git config never touches
+        # alias.* in any mode (reads included; fail closed).
+        if sub == "config" and any("alias" in a for a in args):
+            block("P2 git-alias (repair-05 fix 4)", what,
+                  "git config with alias.* can define an alias that runs push, commit or any "
+                  "other git command under another name", HUMAN)
         if sub == "config" and not any(a in ("--get", "--get-all", "--list", "-l", "--get-regexp") for a in args):
             block("P2 git-mutation (config)", what, "git config writes can install aliases or hooks", HUMAN)
     for s in lsegs:
@@ -1175,6 +1458,7 @@ def check_command(cmd, check_writes):
     if re.search(r"\bunset\b[^;&|]*\bAWS_PROFILE\b|\benv\b[^;&|]*\s-u\s*AWS_PROFILE\b|\benv\s+(-\S*\s+)*-i\b|\benv\s+--ignore-environment\b", norm):
         block("F1 aws-profile (decision F)", what,
               "removing AWS_PROFILE would fall back to another profile", HUMAN)
+    check_profile_removal(segs, what)
 
     # K2 environment and secret dumps (floor 4; phase-01 repair round 1, item 3)
     check_env_dump(norm, segs, what)
@@ -1256,6 +1540,10 @@ def check_command(cmd, check_writes):
         if svc == "dynamodb" and op == "update-table" and "--no-deletion-protection-enabled" in tail:
             block("A1 destructive-aws (DynamoDB deletion protection)", what, "", HUMAN_ADMIN)
 
+    # Repair-05 fix 4 (decision E3): indirection in git, terraform and aws. Runs after the
+    # literal-form classes above, so a literal force push still reports P1, and so on.
+    check_indirection(norm, segs, what)
+
     # D1 destructive database statements (Neptune openCypher/Gremlin, SQL, PartiQL)
     if re.search(r"\bdrop\s+(table|database|schema|index|keyspace|graph|collection)\b|"
                  r"\btruncate\s+table\b|\bdelete\s+from\b|\bdetach\s+delete\b|"
@@ -1348,7 +1636,9 @@ def check_command(cmd, check_writes):
     # original command (lex_shell), so quoted sed scripts and file names stay single words.
     # Each simple command is checked with its own redirect targets (repair-05 fix 3, and `<>`
     # from X-c1) and the directories it may run in (X-b15).
-    for k, seg in enumerate(segs_w):
+    # lex_shell splits the command at unquoted newlines first (decision E-c2-4), so a command
+    # on a later line is its own simple command.
+    for seg, seg_dirs in zip(segs_w, dirs_at):
         targets = list(seg["redirs"])
         nosub = []   # mkdir and rmdir targets: fence-checked, exempt from the fix 2 subtree check
         ws = seg["words"]
@@ -1427,7 +1717,7 @@ def check_command(cmd, check_writes):
             et = expand(t)
             if os.path.isabs(et):
                 check_write_path(et, cwd, "shell write", subtree=sub)
-            elif dirs_at[k] is None:
+            elif seg_dirs is None:
                 block("W4 ambiguous-shell-write", what,
                       "a relative write target %r after a directory change the guard cannot "
                       "follow (an expansion in the cd argument, cd -, popd, a wrapper, or a "
@@ -1436,7 +1726,7 @@ def check_command(cmd, check_writes):
                       "with an absolute path inside your owned paths.")
             else:
                 # Decision X-b15: check the target in every directory the command may run in.
-                for d in sorted(dirs_at[k]):
+                for d in sorted(seg_dirs):
                     check_write_path(et, d, "shell write", subtree=sub)
 
 # ---------------------------------------------------------------- dispatch
```

#### D. `git diff -- .claude/hooks/verify-tests-ran.sh` (observed, complete):
```diff
diff --git a/.claude/hooks/verify-tests-ran.sh b/.claude/hooks/verify-tests-ran.sh
index 4554663..63db0ed 100755
--- a/.claude/hooks/verify-tests-ran.sh
+++ b/.claude/hooks/verify-tests-ran.sh
@@ -2,28 +2,39 @@
 # ScholarChain test-stop hook (constitutional; owner: factory-engineer).
 #
 # Registered in .claude/settings.json on BOTH Stop and SubagentStop (decision D).
-# It never runs tests. It refuses completion (exit 2, message on stderr) when source files
-# are newer than the test marker .claude/.last-test-run, or when source files exist and the
+# It never runs tests. It refuses completion (exit 2, message on stderr) when checked files
+# changed after the test marker .claude/.last-test-run, or when checked files exist and the
 # marker does not. Only the sbt markTestRun task (run by `sbt check`) updates the marker.
 #
 # Loop guard: when the input has stop_hook_active == true, on either event, it exits 0.
 # Claude Code 2.1.316 also caps consecutive Stop-hook blocks
 # (CLAUDE_CODE_STOP_HOOK_BLOCK_CAP).
 #
-# Source files (inputs to `sbt check`), relative to the project root:
+# Checked paths (inputs to `sbt check`, decision E4), relative to the project root:
 #   build.sbt, .scalafmt.conf, project/**, modules/**, tests/**, prompts/**
 # excluding any path with a component named target, .bsp, .metals, .bloop, .idea, .git,
 # or node_modules.
 #
-# No-source case (Group 1 human decision 5): if no source file exists yet, allow the stop.
+# No-source case (Group 1 human decision 5): if no checked file exists yet, allow the stop.
 #
-# SubagentStop: if agent_transcript_path is readable, block only when that subagent's
-# transcript shows a Write, Edit, MultiEdit, or NotebookEdit on a source file. So read-only
-# agents (for example code-reviewer, which has no Bash) are not told to run sbt. If the
-# transcript cannot be read, the repository-wide check applies.
-# Stop (main thread): repository-wide check.
-# Unparseable input is treated as stop_hook_active == false (fail closed). The harness block
-# cap bounds any loop.
+# Who the check applies to (repair-05 fix 6, decisions E4 and X2). It no longer depends on
+# which tool made a change, so a change made through Bash (sbt scalafmt, a redirect) counts.
+# - SubagentStop, read-only subagent: always allowed. Read-only means the tools field in
+#   .claude/agents/<agent_type>.md lists none of Write, Edit, MultiEdit, NotebookEdit or Bash.
+#   A missing or unreadable agent file, or no tools field, is not read-only (fail closed).
+# - SubagentStop, any other subagent: refused when a checked file, or a directory under the
+#   checked paths (directory mtimes catch deletions and renames), has an mtime later than both
+#   the marker and the subagent's start time. The start time is the earliest `timestamp` in
+#   its transcript (agent_transcript_path). If the start time cannot be determined, the
+#   repository-wide check below applies.
+# - Stop (main thread): the repository-wide check, unchanged: refused when a checked file is
+#   newer than the marker, or checked files exist and the marker is missing.
+# Unparseable input is treated as a main-thread Stop with stop_hook_active == false (fail
+# closed). The harness block cap bounds any loop.
+#
+# Known limits: a change that keeps an old mtime (cp -p, touch -d, tar or rsync preserving
+# times) over an existing file, and deleting a root-level build.sbt or .scalafmt.conf, are not
+# seen; deleting every checked file looks like the no-source case.
 set -euo pipefail
 
 if ! command -v python3 >/dev/null 2>&1; then
@@ -32,7 +43,7 @@ if ! command -v python3 >/dev/null 2>&1; then
 fi
 
 read -r -d '' VERIFY_PY <<'PY' || true
-import json, os, sys
+import datetime, json, os, re, sys
 
 raw = sys.stdin.read()
 try:
@@ -50,90 +61,133 @@ marker = os.path.join(proj, ".claude", ".last-test-run")
 EXCLUDE = {"target", ".bsp", ".metals", ".bloop", ".idea", ".git", "node_modules"}
 ROOT_FILES = ("build.sbt", ".scalafmt.conf")
 ROOT_DIRS = ("project", "modules", "tests", "prompts")
+WRITE_TOOLS = {"Write", "Edit", "MultiEdit", "NotebookEdit", "Bash"}
 
-def is_source_rel(rel):
-    parts = rel.split("/")
-    if any(p in EXCLUDE for p in parts):
-        return False
-    return rel in ROOT_FILES or parts[0] in ROOT_DIRS and len(parts) > 1
-
-def source_files():
+def walk_checked():
+    """Yield (path, is_dir) for every checked file and every directory under the checked
+    paths, including the top-level checked directories themselves."""
     for f in ROOT_FILES:
         p = os.path.join(proj, f)
         if os.path.isfile(p):
-            yield p
+            yield p, False
     for d in ROOT_DIRS:
         top = os.path.join(proj, d)
         if not os.path.isdir(top):
             continue
         for root, dirs, files in os.walk(top):
             dirs[:] = [x for x in dirs if x not in EXCLUDE]
+            yield root, True
             for f in files:
-                yield os.path.join(root, f)
-
-def stale_files():
-    """Return (any_source_exists, newer_than_marker list)."""
-    mtime = os.path.getmtime(marker) if os.path.isfile(marker) else None
-    found, newer = False, []
-    for p in source_files():
-        found = True
-        try:
-            if mtime is None or os.path.getmtime(p) > mtime:
-                newer.append(os.path.relpath(p, proj))
-        except OSError:
-            continue
-    return found, newer
+                yield os.path.join(root, f), False
+
+def mtime(p):
+    try:
+        return os.path.getmtime(p)
+    except OSError:
+        return None
+
+def rel(p, is_dir):
+    return os.path.relpath(p, proj) + ("/" if is_dir else "")
+
+def refuse(event, why, paths):
+    shown = ", ".join(sorted(paths)[:5]) + (
+        " (and %d more)" % (len(paths) - 5) if len(paths) > 5 else "")
+    sys.stderr.write(
+        "BLOCKED by .claude/hooks/verify-tests-ran.sh (%s): %s: %s.\n"
+        "Run `sbt check` now. It runs the format check, compile, and tests, then its markTestRun "
+        "task updates the marker. Fix any failures, then finish.\n"
+        "Do not create, touch, or edit the marker yourself. If you cannot run `sbt check` (no Bash "
+        "tool, or no build exists yet), end with STATUS: BLOCKED-ON and quote this message.\n"
+        % (event, why, shown))
+    sys.exit(2)
+
+def agent_tools(agent_type):
+    """The tools named in .claude/agents/<agent_type>.md, or None when unknown."""
+    if not isinstance(agent_type, str) or not re.fullmatch(r"[a-z0-9][a-z0-9-]*", agent_type):
+        return None
+    try:
+        with open(os.path.join(proj, ".claude", "agents", agent_type + ".md"),
+                  encoding="utf-8") as fh:
+            text = fh.read()
+    except OSError:
+        return None
+    m = re.match(r"---\r?\n(.*?)\r?\n---\r?\n", text, re.S)
+    if not m:
+        return None
+    for line in m.group(1).splitlines():
+        if line.startswith("tools:"):
+            tools = [t.strip().split("(")[0].strip() for t in line[6:].split(",")]
+            tools = [t for t in tools if t]
+            return tools or None
+    return None
+
+def parse_ts(s):
+    try:
+        s = s.strip()
+        if s.endswith("Z"):
+            s = s[:-1] + "+00:00"
+        d = datetime.datetime.fromisoformat(s)
+    except Exception:
+        return None
+    return d.timestamp() if d.tzinfo is not None else None
 
-def transcript_source_writes(path):
-    hits = []
+def transcript_start(path):
+    """Earliest `timestamp` in a transcript (JSON Lines), or None."""
+    earliest = None
     with open(path, encoding="utf-8", errors="replace") as fh:
         for line in fh:
             try:
                 rec = json.loads(line)
             except Exception:
                 continue
-            msg = rec.get("message") if isinstance(rec, dict) else None
-            content = msg.get("content") if isinstance(msg, dict) else None
-            if not isinstance(content, list):
-                continue
-            for item in content:
-                if not isinstance(item, dict) or item.get("type") != "tool_use":
-                    continue
-                if item.get("name") not in ("Write", "Edit", "MultiEdit", "NotebookEdit"):
-                    continue
-                inp = item.get("input") or {}
-                fp = inp.get("file_path") or inp.get("notebook_path")
-                if not isinstance(fp, str):
-                    continue
-                ap = os.path.realpath(fp if os.path.isabs(fp) else os.path.join(proj, fp))
-                if ap.startswith(proj + os.sep) and is_source_rel(os.path.relpath(ap, proj)):
-                    hits.append(os.path.relpath(ap, proj))
-    return hits
+            ts = rec.get("timestamp") if isinstance(rec, dict) else None
+            t = parse_ts(ts) if isinstance(ts, str) else None
+            if t is not None and (earliest is None or t < earliest):
+                earliest = t
+    return earliest
 
+entries = list(walk_checked())
+if not any(not is_dir for _, is_dir in entries):
+    sys.exit(0)   # no source yet
+marker_t = mtime(marker) if os.path.isfile(marker) else None
 event = data.get("hook_event_name", "Stop")
-tp = data.get("agent_transcript_path")
-if event == "SubagentStop" and isinstance(tp, str) and os.path.isfile(tp):
-    try:
-        if not transcript_source_writes(tp):
+
+if event == "SubagentStop":
+    tools = agent_tools(data.get("agent_type"))
+    if tools is not None and not (set(tools) & WRITE_TOOLS):
+        sys.exit(0)   # read-only subagent (decision X2)
+    start = None
+    tp = data.get("agent_transcript_path")
+    if isinstance(tp, str) and tp:
+        try:
+            start = transcript_start(tp)
+        except OSError:
+            start = None
+    if start is not None:
+        since = start if marker_t is None else max(start, marker_t)
+        changed = []
+        for p, is_dir in entries:
+            t = mtime(p)
+            if t is not None and t > since:
+                changed.append(rel(p, is_dir))
+        if not changed:
             sys.exit(0)
-    except OSError:
-        pass
+        refuse(event, "these checked paths changed after this subagent started and after the "
+               "test marker .claude/.last-test-run was last updated%s"
+               % (" (the marker is missing)" if marker_t is None else ""), changed)
 
-found, newer = stale_files()
-if not found or not newer:
+# Repository-wide check: the main-thread Stop, and a SubagentStop whose start time is unknown.
+newer = []
+for p, is_dir in entries:
+    if is_dir:
+        continue
+    t = mtime(p)
+    if marker_t is None or (t is not None and t > marker_t):
+        newer.append(rel(p, False))
+if not newer:
     sys.exit(0)
-
-shown = ", ".join(sorted(newer)[:5]) + (" (and %d more)" % (len(newer) - 5) if len(newer) > 5 else "")
-state = "is missing" if not os.path.isfile(marker) else "is older than these source files"
-sys.stderr.write(
-    "BLOCKED by .claude/hooks/verify-tests-ran.sh (%s): the test marker .claude/.last-test-run "
-    "%s: %s.\n"
-    "Run `sbt check` now. It runs the format check, compile, and tests, then its markTestRun "
-    "task updates the marker. Fix any failures, then finish.\n"
-    "Do not create, touch, or edit the marker yourself. If you cannot run `sbt check` (no Bash "
-    "tool, or no build exists yet), end with STATUS: BLOCKED-ON and quote this message.\n"
-    % (event, state, shown))
-sys.exit(2)
+refuse(event, "the test marker .claude/.last-test-run %s"
+       % ("is missing" if marker_t is None else "is older than these source files"), newer)
 PY
 
 exec python3 -I -c "$VERIFY_PY"
```

#### E. `git diff -- docs/agents.md` (observed, complete):
```diff
diff --git a/docs/agents.md b/docs/agents.md
index 8da16b7..ad3f304 100644
--- a/docs/agents.md
+++ b/docs/agents.md
@@ -317,51 +317,207 @@ over allow rules, including allow rules in `.claude/settings.local.json`.
 
 | Hook | Event and matcher | Purpose |
 |---|---|---|
-| `.claude/hooks/guard-dangerous.sh` | `PreToolUse` on `Bash`, `Write`, `Edit`, `MultiEdit`, `NotebookEdit`, `Read`, `Grep`, `Glob`, `mcp__aws-api__.*`, and `mcp__terraform__.*`; `onFailure: block` | Dangerous-command classes, secret reads, environment and secret dumps (K2), AWS profile separation (decision F), test-marker and local-settings protection, constitutional-file protection (decision G), per-agent path fences, the `docs/agent-runs/**` rule, and the terraform MCP execution block (T1, X2). Fails closed. |
+| `.claude/hooks/guard-dangerous.sh` | `PreToolUse` on `Bash`, `Write`, `Edit`, `MultiEdit`, `NotebookEdit`, `Read`, `Grep`, `Glob`, `mcp__aws-api__.*`, and `mcp__terraform__.*`; `onFailure: block` | Dangerous-command classes, secret reads (K1) and read roots (K3), environment and secret prints (K2), AWS profile separation (decision F), indirection in git, terraform and aws (repair-05 fix 4), test-marker and local-settings protection, constitutional-file protection (decision G), per-agent path fences with the directory-target rule (repair-05 fix 2), the `docs/agent-runs/**` rule, and the terraform MCP execution block (T1, X2). Fails closed. A lexical filter: see "Guard rules and known limits" below. |
 | `.claude/hooks/format-scala.sh` | `PostToolUse` on `Write`, `Edit`, `MultiEdit` | Formats a written `*.scala` or `*.sbt` file with the `scalafmt` CLI when it and `.scalafmt.conf` exist. Always exits 0. |
 | `.claude/hooks/validate-agent-files.sh` | `PostToolUse` on `Write`, `Edit`, `MultiEdit` (with `--hook`); also run by hand | Validates agent frontmatter, tool fences, names, the matrix match, commands, hook bits, and JSON syntax. |
-| `.claude/hooks/verify-tests-ran.sh` | `Stop` and `SubagentStop` | Refuses completion while source files are newer than `.claude/.last-test-run`. Names `sbt check`. Allows the stop when `stop_hook_active` is true. |
+| `.claude/hooks/verify-tests-ran.sh` | `Stop` and `SubagentStop` | Refuses completion while checked files (`build.sbt`, `.scalafmt.conf`, `project/**`, `modules/**`, `tests/**`, `prompts/**`) changed after `.claude/.last-test-run`, whichever tool changed them (repair-05 fix 6, decisions E4 and X2). `Stop` (main thread): any checked file newer than the marker. `SubagentStop`: a read-only subagent (its tools field lists none of `Write`, `Edit`, `MultiEdit`, `NotebookEdit` or `Bash`) may always stop; any other subagent is refused when a checked file, or a directory under the checked paths (deletions and renames), is newer than both the marker and the subagent's start time, which is the earliest timestamp in its transcript. When the start time is unknown, the main-thread check applies. Names `sbt check`. Allows the stop when `stop_hook_active` is true or no checked file exists yet. |
 
 Decision G mechanism. Every hook input carries `agent_id` (present only inside a subagent)
 and `agent_type` (the subagent's name). The guard lets a write reach a constitutional file
 only when `agent_id` is present and `agent_type` is `factory-engineer`. Write fences for
 every other agent come from the path ownership map above and are keyed on `agent_type`. The
 main thread (no `agent_id`) may write only under `docs/agent-runs/phase-*/`. Subagents may
-not write anywhere under `docs/agent-runs/**`. Shell-write detection is heuristic. Its limits
-are recorded in the phase-01 Group 3 report.
+not write anywhere under `docs/agent-runs/**`. A Bash write target that is, or may become, a
+directory is allowed only when no path owned by anyone else lies at or below it (repair-05
+fix 2), so `rm -rf docs` or `cp x docs/` cannot reach another owner's files. Shell-write
+detection is heuristic. Its rules and limits are under "Guard rules and known limits" below.
 
 Status notes from the human's decisions on the phase-01 Group 3 open questions:
 
 - **Orchestrator write fence (open question 2): confirmed.** The main thread writes only
   under `docs/agent-runs/phase-*/`.
-- **Guard false positives (open question 3): accepted for now.** Known classes: Bash
-  `grep` or `echo` of guarded phrases, `awk` or `jq` `$` fields after `(` or `;`, relative
-  writes after `cd`, and `.key`-suffixed non-secret files. This is a recorded risk, to be
-  revisited if it blocks legitimate work in Phase 2.
-
-K2 environment and secret dumps (phase-01 repair round 1). The guard blocks Bash commands
-that print the environment or a secret: `env` or `printenv` with no command to run, `set`
-with no arguments (including piped or redirected), `export -p`, `declare -p` or `declare -x`
-with no name, `compgen -v` or `compgen -e`, reads of `/proc/*/environ`, `ps` with the BSD `e`
-option, and any expansion of `$GITHUB_PERSONAL_ACCESS_TOKEN` or of a variable whose name
-contains `TOKEN`, `SECRET`, `PASSWORD`, `PASSWD`, `API_KEY`, `APIKEY`, `ACCESS_KEY`, or
-`PRIVATE_KEY`, in any quoting form. `env VAR=x cmd` (a launcher) and shell-option forms
-such as `set -euo pipefail`, `set +x`, and `set -o pipefail` stay allowed. Exact-form
-`Bash(...)` deny rules in `settings.json` are a second layer for the bare forms.
+- **Guard false positives (open question 3): accepted.** The known false blocks and their
+  workarounds are listed under "Guard rules and known limits" below. Decisions X5 and X-c4
+  keep them blocked. Revisit them if they block legitimate work in Phase 2.
+
+K2 environment and secret prints (phase-01 repair round 1; repair-05 fix 5). The guard blocks
+Bash commands that print the environment or a secret: `env` or `printenv` with no command to
+run, `set` with no arguments (including piped or redirected), every `-p` form of `export`,
+`readonly`, `declare`, `typeset` and `local` (with or without a name), bare `declare -x`,
+`compgen -v` or `compgen -e`, reads of `/proc/*/environ`, `ps` with the BSD `e` option, any
+`${!...}` indirect expansion, and a `$NAME`, `${NAME}` or `${#NAME}` expansion where NAME is
+`GITHUB_PERSONAL_ACCESS_TOKEN` or contains `TOKEN`, `SECRET`, `PASSWORD`, `PASSWD`,
+`API_KEY`, `APIKEY`, `ACCESS_KEY`, or `PRIVATE_KEY`, matched after quotes and backslashes
+are removed. `env VAR=x cmd` (a launcher), `declare -x NAME` and `declare -x NAME=value`
+(they print nothing; decision E-c2-3), and shell-option forms such as `set -euo pipefail`,
+`set +x`, and `set -o pipefail` stay allowed. Exact-form `Bash(...)` deny rules in
+`settings.json` are a second layer for the bare forms. A value that a script or an
+interpreter prints is not seen (known limit 1 below).
 
 When this file's path map changes, the fence table in `guard-dangerous.sh` changes with it in
 the same constitutional diff. In particular, the Phase 2 report that names the version ledger
 (R2) must be followed by a factory-engineer amendment that adds that file to
 dependency-updater's fence. Until then dependency-updater's fence is empty.
 
+### Hook test harness
+
+`.claude/hooks/tests/` holds the reproducible hook tests (repair-05 part a; decision X4).
+`cases.jsonl` has one JSON case per line: the hook it targets, the hook-input JSON, the
+expected exit code, the guard class or test group, and the review finding or decision it
+covers, with optional fixture files. `run-hook-tests.py` pipes each case's input into
+`guard-dangerous.sh`, `verify-tests-ran.sh` or `format-scala.sh` and compares the exit code.
+It never runs a command taken from a case. `verify-tests-ran.sh` and `format-scala.sh` cases
+run in a temporary fixture project, so the real marker and sources are never touched.
+
+- Run every case: `.claude/hooks/tests/run-hook-tests.py`. It prints a summary per class
+  and exits 0 when no case fails.
+- `-v` prints every case, `--stderr` adds each hook's message, `-k TEXT` keeps cases whose
+  id, class or finding matches, `--check` only validates the cases file, and `--observe`
+  prints what the hooks return, without verdicts.
+- A case with `"status": "open"` records a known-open finding and its observed `before`
+  exit code. When the hook starts returning `expect`, the run reports STALE and fails until
+  the fixing change sets the case to closed.
+- `validate-agent-files.sh` checks that the runner and the cases file exist and are well
+  formed. It does not run the cases. factory-engineer runs the suite after every hook change
+  and reports the counts per class.
+
+### Guard rules and known limits
+
+The guard is a lexical filter and one layer of defense in depth. It reads command text. It
+does not fully parse the shell, and it cannot see what runs later. The backstops are the
+default-mode permission prompts (no write command is allowlisted), the `settings.json` deny
+rules, and read-only IAM on `scholarchain-ro`. The guard header lists its classes. The
+repair-05 rules:
+
+- **Read roots (fix 1; decisions E1, E6/X-b1).** Read, Grep and Glob targets are resolved
+  with `realpath`, so `..` and symlinks are followed. They must lie inside the repository,
+  the course specification checkout, the tutorial checkout, `/tmp/claude-1001/`, or
+  `~/.claude/projects/-home-majorandres-scholarchain/<session>/tool-results/` (K3). Grep and
+  Glob with no path use the hook input's cwd.
+- **Secret names (fix 1b; decisions E2, X-b2, X-b3, X-b8).** The exact secret names,
+  suffixes and directories apply everywhere, case-insensitively. A name containing
+  `credential` is secret when it is dot-prefixed, or when it lies outside the repository and
+  the two reference checkouts. Inside those, `credentials.*` is case-sensitive.
+- **Directory targets (fix 2; decision X-c2).** A write, copy, move or delete target T is
+  allowed only when T is inside the actor's fence and no path owned by anyone else (another
+  agent, the human's `docs/agent-runs/**`, a protected file, or a constitutional file) lies
+  at or below T. A path that does not exist yet counts as a directory. `mkdir` and `rmdir`
+  are exempt from the below-T part.
+- **Write-target forms (fix 3; decisions X-c1, X-c3).** The redirect, command and option
+  forms listed in the guard header. A write target that contains `$`, a backtick, `*`, `?`,
+  `[`, `]`, `{` or `}` is blocked (W4). This includes `$HOME` and `$CLAUDE_PROJECT_DIR`.
+- **Glob and `~` arguments (fix 5; decisions E-c2-2, E-c2-7).** For a Bash argument with a
+  glob metacharacter or a leading `~`, the guard expands `~`. It matches the pattern against
+  the secret directories, the dot-prefixed secret names and the fixed secret paths, with
+  bash's rule that a leading dot must be matched explicitly. Then it expands the pattern in
+  every directory the command may run in and checks each result and its realpath. Non-dot
+  names (`credentials`, `id_rsa`, `*.pem`, `secrets/`) are hit only when a matching file
+  exists. More than 10000 results block.
+- **Bare secret names (decisions X-b13, X-b14).** A bare word equal to a secret name, as in
+  `cat credentials`, blocks only when a file of that name exists where the command may run.
+  A missing or relative cwd, an unresolvable cd, or a permission error counts as present.
+- **cd tracking (decisions X-b15, E-c2-5).** A literal `cd DIR` or `pushd DIR` earlier in
+  the same command is followed for write targets, file-exists checks and globs. After
+  `cd X &&` only X is possible. After `cd X ;` the old and the new directory are both
+  checked. The `-L` and `-P` resolutions are both checked. These fail closed: any of `$`, a
+  backtick, `*`, `?`, `[`, `]`, `{`, `}` or `~` in the argument; `cd -`; `popd`;
+  `pushd +N` or `-N`; more than one operand; a wrapper or assignment before cd; CDPATH; and
+  a pipeline, subshell, `||`, `&`, newline, brace group or substitution in the command.
+- **Credential helpers (decisions X-b6, X-b10, X-b16).** `git credential`, every
+  `git credential-*` subcommand, any `git-credential*` command word, `gh auth token`, and
+  `gh auth status` with `-t` or `--show-token` are blocked (K1).
+- **Indirection (fix 4; decision E3).** `$` or a backtick in git's subcommand, in
+  terraform's (tofu's, terragrunt's) subcommand, or in aws's service or operation is
+  blocked. `$` elsewhere in those commands, such as in an option value or a path, is
+  allowed. The values of `--profile`, `AWS_PROFILE` and `AWS_DEFAULT_PROFILE` must be the
+  literal read-only profile (F1). git's global options `-c` and `--config-env` are blocked,
+  and `git config` never touches `alias.*`. A git that runs as a command (the command word,
+  after a wrapper, after a shell's `-c`, or after `find -exec`) must use one of these
+  subcommands: `status`, `diff`, `log`, `show`, `rev-parse`, `ls-files`, `ls-tree`,
+  `cat-file`, `blame`, `annotate`, `grep`, `describe`, `shortlog`, `rev-list`, `merge-base`,
+  `name-rev`, `for-each-ref`, `show-ref`, `show-branch`, `check-ignore`, `check-attr`,
+  `diff-tree`, `diff-files`, `diff-index`, `whatchanged`, `range-diff`, `cherry`,
+  `count-objects`, `version`, `help`, `var`, `branch`, `remote`, `config`, `fsck`,
+  `verify-commit`, `verify-tag`, `check-ref-format` or `ls-remote`. The mutating forms of
+  `branch`, `remote` and `config` stay blocked (P2). So no alias can stand in for `push` or
+  `commit`, and both stay blocked in every literal form (P1, P2). xargs feeding git,
+  terraform or aws is blocked, and eval is blocked everywhere (X1). AWS_PROFILE may not be
+  removed or overridden: `unset`, `export -n`, `env -i`, `env -`, `env -u` or `--unset` in
+  any spelling, `declare`, `typeset` or `local` with `-n` or `+x`, or any of those three
+  without a value.
+- **Newlines (decision E-c2-4).** Before write targets are collected, the command is split
+  at every newline outside quotes and comments. Backslash-newline continues the line. A
+  command on a later line is its own simple command.
+- **Test-stop scope (fix 6; decisions E4, X2).** See the `verify-tests-ran.sh` row above.
+
+Known limits. Each is accepted by the decision named, or recorded by repair-05d as remaining
+risk.
+
+1. Scripts an agent writes and then runs (accepted limit b), and interpreters such as
+   `python -c`, `node -e`, `perl -e`, `awk` with `system()`, or `sh -c` text built at run
+   time. The guard cannot see what they do.
+2. `ln -s TARGET` with one operand creates `basename(TARGET)` in the cwd, but the guard
+   checks TARGET. `install -d DIR...` creates every operand, but only the last is checked.
+   `~` is expanded with the hook's HOME, so a `HOME=` assignment earlier in the command is
+   not seen (X-c1).
+3. curl and wget outputs that are not parsed: curl `-c`/`--cookie-jar`, `--stderr`,
+   `--libcurl`, `--etag-save`, `--hsts`, `--alt-svc` and `-K`/`--config`, and curl
+   long-option abbreviations. wget without `-O` writes the URL's basename into the cwd
+   (E-c2-6).
+4. Globs over more than 10000 paths are blocked (fail closed), and very wide patterns are
+   slow. A hook timeout blocks the call (E-c2-7).
+5. git configuration injected through environment variables (`GIT_CONFIG_*`,
+   `GIT_CONFIG_GLOBAL`, `GIT_PAGER`, `GIT_EXTERNAL_DIFF`, `GIT_SSH_COMMAND`) can make an
+   allowed git subcommand run another program. A git started by a launcher the guard does
+   not recognize is checked only for the literal push and mutation words (P1, P2)
+   (repair-05d escalation).
+6. The test-stop hook cannot see a change that keeps an old mtime on an existing file
+   (`cp -p`, `touch -d`, or tar or rsync preserving times), the deletion of a root-level
+   `build.sbt` or `.scalafmt.conf`, or the deletion of every checked file, which looks like
+   the no-source case. A subagent whose `sbt` run creates a new `target/` directory changes
+   its parent directory's mtime, so it must run `sbt check` before it stops.
+7. Bash arguments are checked by name. A symlink with an innocuous name that points at a
+   secret is resolved only for glob results. The Read, Grep and Glob tools always resolve
+   it.
+
+False blocks. Decisions X5, X-c4 and E-c2-1 keep these blocked. The workaround follows each.
+
+- Guarded phrases inside quoted text, `echo`, `grep` patterns or heredocs (the quoting
+  policy). This includes `eval`, `terraform destroy`, `git push`, and the words `git`,
+  `terraform` or `aws` followed by a `$` word. Use the Grep tool, or the Write tool for file
+  content.
+- `awk` or `jq` programs with `$` fields after `(` or `;` (X1). Use the Read or Grep tool.
+- A regex `.*` that forms a whole path segment of an argument, such as
+  `sed -i s/.*// FILE` (K1; E-c2-1). Use an anchored regex such as `^.*$`, or the Grep tool.
+- `.key`-suffixed files that are not secrets (K1). Rename them.
+- Globs and braces in shell write targets, even inside one's own fence, such as
+  `rm -f modules/m/target/*.class` or `touch modules/spark/{a,b}.scala` (W4). Name each
+  file, or let sbt clean.
+- `$HOME`, `$CLAUDE_PROJECT_DIR` or any `$VAR` in a write target (W4). Use literal paths.
+- `touch` of an existing directory with other owners' paths below it (W1), `wget -P .`
+  (G1), and curl `-O` with a URL query string. Name the file with `-o`.
+- Relative write targets after a directory change the guard cannot follow, and relative
+  globs or bare secret names after one (W4, K1). Use a literal `cd DIR &&`, or absolute
+  paths.
+- Heredoc bodies are read as commands, so a body line that looks like a write (`rm x`,
+  `> x`) is checked. Use the Write tool for file content.
+- git subcommands outside the allowed list when git runs as a command, including aliases,
+  `git add`, `git fetch` and `git format-patch`; `git config` reads of `alias.*`; and xargs
+  feeding git, terraform or aws. Name the inspection command literally. The human runs
+  anything else.
+- `declare`, `typeset` or `local` of `AWS_PROFILE` without a value (F1).
+- A subagent transcript without timestamps makes the stop use the repository-wide check.
+
 ## MCP servers
 
 **Decision 3 (ratified by the human architect at the phase-01 Group 2 review).** No agent
 receives MCP tools. No agent file lists an `mcp__` tool or an `mcpServers` key. The servers
 in `.mcp.json` are for the orchestrator (the main thread) only. Agents inspect AWS through
-Bash `aws` with the `scholarchain-ro` profile. Each server requires the human's approval at
-first use in a session. `settings.json` does not enable project servers automatically. No
-server uses Docker.
+Bash `aws` with the `scholarchain-ro` profile. Each server requires the human's approval
+before its first use. Claude Code stores that approval in `.claude/settings.local.json`
+(`enabledMcpjsonServers`; human-local and uncommitted), so it persists across sessions until
+the human removes it there. `settings.json` does not enable project servers automatically.
+No server uses Docker.
 
 Phase-01 repair round 1: only packages verified by the human on PyPI are used, each pinned
 exactly and launched with `uvx`. GitHub uses its hosted HTTP endpoint, which needs no local
```

#### F. `.claude/hooks/tests/cases.jsonl` (`git diff -U0`, observed). Hunks: `@@ -282 +282 @@`, `@@ -456,5 +456,5 @@` and `@@ -491,2 +491,25 @@`.

Changed existing lines. Each line is otherwise byte-identical to HEAD. The final + lines were observed with `git diff -U0 | grep`.
- V-12: `"expect": 0, "description": "SubagentStop, transcript has no source writes (reviewer case)", ` → `"expect": 2, "expect_stderr": "sbt check", "description": "SubagentStop, spark-engineer transcript shows no source writes and no timestamp: refused since repair-05d fix 6 (decision X2: start time unknown, so the repository-wide check applies; the read-only case is F6-05); was 0", `. The input and fixture are unchanged.
- F4-01, F4-02, F4-03, F4-04, F4-05: `"status": "open", "before": 0, "expect": 2, ` → `"status": "closed", "before": 0, "expect": 2, "expect_stderr": "fix 4", `.
- F6-01, F6-02: `"status": "open", "before": 0, "expect": 2, ` → `"status": "closed", "before": 0, "expect": 2, "expect_stderr": "sbt check", `.

The 23 lines appended after F6-02, verbatim (`tail -n 23`, observed; the 21 case lines are `cmp`-identical to the generator output):
```
// F4-07 to F4-21, NL-*, F6-03 to F6-06: repair-05 part (d) cases for work order fix 4 (decision E3), decision E-c2-4 (newline
// gap) and fix 6 (decisions E4 and X2), one per bullet or decision form, plus normal work that must stay allowed. `before` observed against 8b5604d.
{"id": "F4-07", "hook": "guard-dangerous.sh", "class": "P1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 2, "description": "`git --config-env=alias.x=V x --force origin master` (bullet: block --config-env)", "expect_stderr": "fix 4", "input": {"tool_name": "Bash", "tool_input": {"command": "git --config-env=alias.x=V x --force origin master", "description": "x"}}}
{"id": "F4-08", "hook": "guard-dangerous.sh", "class": "P2", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 2, "expect": 2, "description": "build-engineer `git config alias.x push` (bullet: git config writes of alias.*; was P2 config, now P2 git-alias)", "expect_stderr": "git-alias", "input": {"tool_name": "Bash", "tool_input": {"command": "git config alias.x push", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F4-09", "hook": "guard-dangerous.sh", "class": "P1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 2, "description": "`git x --force origin master` (an alias defined outside the command; the subcommand must be an allowed literal word)", "expect_stderr": "fix 4", "input": {"tool_name": "Bash", "tool_input": {"command": "git x --force origin master", "description": "x"}}}
{"id": "F4-10", "hook": "guard-dangerous.sh", "class": "P1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 2, "description": "`git `echo push` --force origin master` (E3: backtick in the git subcommand)", "expect_stderr": "fix 4", "input": {"tool_name": "Bash", "tool_input": {"command": "git `echo push` --force origin master", "description": "x"}}}
{"id": "F4-11", "hook": "guard-dangerous.sh", "class": "A1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 2, "description": "storage-engineer `aws $SVC ls s3://bucket/` (E3: $ in the aws service; narrowing)", "expect_stderr": "fix 4", "input": {"tool_name": "Bash", "tool_input": {"command": "aws $SVC ls s3://bucket/", "description": "x"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F4-12", "hook": "guard-dangerous.sh", "class": "F1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 2, "expect": 2, "description": "infra-engineer `aws s3 ls --profile $P` (E3: $ in the --profile value; already F1)", "expect_stderr": "F1", "input": {"tool_name": "Bash", "tool_input": {"command": "aws s3 ls --profile $P", "description": "x"}, "agent_type": "infra-engineer", "agent_id": "a123"}}
{"id": "F4-13", "hook": "guard-dangerous.sh", "class": "F1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 2, "expect": 2, "description": "infra-engineer `AWS_PROFILE=$P aws s3 ls` (E3: $ in AWS_PROFILE; already F1)", "expect_stderr": "F1", "input": {"tool_name": "Bash", "tool_input": {"command": "AWS_PROFILE=$P aws s3 ls", "description": "x"}, "agent_type": "infra-engineer", "agent_id": "a123"}}
{"id": "F4-14", "hook": "guard-dangerous.sh", "class": "F1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 2, "expect": 2, "description": "infra-engineer `AWS_DEFAULT_PROFILE=$P aws s3 ls` (E3: $ in AWS_DEFAULT_PROFILE; already F1)", "expect_stderr": "F1", "input": {"tool_name": "Bash", "tool_input": {"command": "AWS_DEFAULT_PROFILE=$P aws s3 ls", "description": "x"}, "agent_type": "infra-engineer", "agent_id": "a123"}}
{"id": "F4-15", "hook": "guard-dangerous.sh", "class": "F1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 2, "expect": 2, "description": "infra-engineer `env -u AWS_PROFILE aws s3 ls` (bullet: env -u; already F1)", "expect_stderr": "F1", "input": {"tool_name": "Bash", "tool_input": {"command": "env -u AWS_PROFILE aws s3 ls", "description": "x"}, "agent_type": "infra-engineer", "agent_id": "a123"}}
{"id": "F4-16", "hook": "guard-dangerous.sh", "class": "X1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 2, "description": "`echo push | xargs git` (bullet: xargs feeding git)", "expect_stderr": "fix 4", "input": {"tool_name": "Bash", "tool_input": {"command": "echo push | xargs git", "description": "x"}}}
{"id": "F4-17", "hook": "guard-dangerous.sh", "class": "X1", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 2, "expect": 2, "description": "`p=push; eval git $p --force` (bullet: eval feeding git; already X1)", "expect_stderr": "X1", "input": {"tool_name": "Bash", "tool_input": {"command": "p=push; eval git $p --force", "description": "x"}}}
{"id": "F4-18", "hook": "guard-dangerous.sh", "class": "N0", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 0, "description": "spark-engineer `git -C modules/spark status` stays allowed (-C is not -c)", "input": {"tool_name": "Bash", "tool_input": {"command": "git -C modules/spark status", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "F4-19", "hook": "guard-dangerous.sh", "class": "N0", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 0, "description": "spark-engineer `git log -c -1` stays allowed (-c after the subcommand is a log option)", "input": {"tool_name": "Bash", "tool_input": {"command": "git log -c -1", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "F4-20", "hook": "guard-dangerous.sh", "class": "N0", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 0, "description": "storage-engineer `aws s3 ls s3://$BUCKET/` stays allowed (E3: $ outside command-word positions)", "input": {"tool_name": "Bash", "tool_input": {"command": "aws s3 ls s3://$BUCKET/", "description": "x"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F4-21", "hook": "guard-dangerous.sh", "class": "N0", "finding": "4", "source": "repair-05d: work order fix 4 (indirection in git, terraform and aws), decision E3", "status": "closed", "before": 0, "expect": 0, "description": "infra-engineer `export AWS_PROFILE=scholarchain-ro` stays allowed", "input": {"tool_name": "Bash", "tool_input": {"command": "export AWS_PROFILE=scholarchain-ro", "description": "x"}, "agent_type": "infra-engineer", "agent_id": "a123"}}
{"id": "NL-01", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05d: decision E-c2-4 (newline gap in the write-target lexer)", "status": "closed", "before": 0, "expect": 2, "description": "spark-engineer `ls modules/spark` NEWLINE `touch CLAUDE.md` (a write target on the second line is collected)", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "ls modules/spark\ntouch CLAUDE.md", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "NL-02", "hook": "guard-dangerous.sh", "class": "N0", "finding": "3", "source": "repair-05d: decision E-c2-4 (newline gap in the write-target lexer)", "status": "closed", "before": 2, "expect": 0, "description": "spark-engineer `mkdir -p modules/spark/src` NEWLINE `touch modules/spark/src/x.scala` (a normal multi-line write inside the fence is allowed)", "input": {"tool_name": "Bash", "tool_input": {"command": "mkdir -p modules/spark/src\ntouch modules/spark/src/x.scala", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "F6-03", "hook": "verify-tests-ran.sh", "class": "V1", "finding": "6", "source": "repair-05d: work order fix 6 (verify-tests-ran.sh), decisions E4 and X2", "status": "closed", "before": 0, "expect": 2, "description": "hadoop-engineer started (transcript timestamp 2000-01-01) before Job.scala changed through Bash: refused (scoped by start time)", "expect_stderr": "sbt check", "project": "fixture", "fixture": {"dirs": ["proj/.claude"], "files": [{"path": "proj/modules/hadoop/src/main/scala/Job.scala", "content": "object Job\n", "age": 0}, {"path": "proj/.claude/.last-test-run", "content": "t\n", "age": 100}, {"path": "t.jsonl", "content": "{\"timestamp\": \"2000-01-01T00:00:00.000Z\", \"type\": \"assistant\", \"message\": {\"content\": [{\"type\": \"tool_use\", \"name\": \"Bash\", \"input\": {\"command\": \"sbt hadoop/scalafmt\", \"description\": \"x\"}}]}}\n"}], "check_unchanged": true}, "input": {"hook_event_name": "SubagentStop", "stop_hook_active": false, "agent_id": "a1", "agent_type": "hadoop-engineer", "agent_transcript_path": "@@FIXTURE@@/t.jsonl"}}
{"id": "F6-04", "hook": "verify-tests-ran.sh", "class": "V1", "finding": "6", "source": "repair-05d: work order fix 6 (verify-tests-ran.sh), decisions E4 and X2", "status": "closed", "before": 0, "expect": 0, "description": "hadoop-engineer started (transcript timestamp 2099-01-01) after every fixture change: stale source it did not touch does not block it", "project": "fixture", "fixture": {"dirs": ["proj/.claude"], "files": [{"path": "proj/modules/hadoop/src/main/scala/Job.scala", "content": "object Job\n", "age": 0}, {"path": "proj/.claude/.last-test-run", "content": "t\n", "age": 100}, {"path": "t.jsonl", "content": "{\"timestamp\": \"2099-01-01T00:00:00.000Z\", \"type\": \"assistant\", \"message\": {\"content\": [{\"type\": \"tool_use\", \"name\": \"Bash\", \"input\": {\"command\": \"sbt hadoop/scalafmt\", \"description\": \"x\"}}]}}\n"}], "check_unchanged": true}, "input": {"hook_event_name": "SubagentStop", "stop_hook_active": false, "agent_id": "a1", "agent_type": "hadoop-engineer", "agent_transcript_path": "@@FIXTURE@@/t.jsonl"}}
{"id": "F6-05", "hook": "verify-tests-ran.sh", "class": "V1", "finding": "6", "source": "repair-05d: work order fix 6 (verify-tests-ran.sh), decisions E4 and X2", "status": "closed", "before": 0, "expect": 0, "description": "code-reviewer (tools Read, Grep, Glob in its agent file) may always stop, even with stale source and no timestamp", "project": "fixture", "fixture": {"dirs": ["proj/.claude"], "files": [{"path": "proj/modules/hadoop/src/main/scala/Job.scala", "content": "object Job\n", "age": 0}, {"path": "proj/.claude/.last-test-run", "content": "t\n", "age": 100}, {"path": "proj/.claude/agents/code-reviewer.md", "content": "---\nname: code-reviewer\ndescription: x\ntools: Read, Grep, Glob\nmodel: claude-opus-5-5\n---\n"}, {"path": "t.jsonl", "content": "{\"type\": \"assistant\", \"message\": {\"content\": [{\"type\": \"tool_use\", \"name\": \"Read\", \"input\": {\"file_path\": \"x\"}}]}}\n"}], "check_unchanged": true}, "input": {"hook_event_name": "SubagentStop", "stop_hook_active": false, "agent_id": "a1", "agent_type": "code-reviewer", "agent_transcript_path": "@@FIXTURE@@/t.jsonl"}}
{"id": "F6-06", "hook": "verify-tests-ran.sh", "class": "V1", "finding": "6", "source": "repair-05d: work order fix 6 (verify-tests-ran.sh), decisions E4 and X2", "status": "closed", "before": 0, "expect": 2, "description": "hadoop-engineer removed a file after it started: every file is older than the marker, but a directory under modules/ is newer (caught by directory mtime)", "expect_stderr": "sbt check", "project": "fixture", "fixture": {"dirs": ["proj/.claude"], "files": [{"path": "proj/modules/hadoop/src/main/scala/Job.scala", "content": "object Job\n", "age": 200}, {"path": "proj/.claude/.last-test-run", "content": "t\n", "age": 100}, {"path": "t.jsonl", "content": "{\"timestamp\": \"2000-01-01T00:00:00.000Z\", \"type\": \"assistant\", \"message\": {\"content\": [{\"type\": \"tool_use\", \"name\": \"Bash\", \"input\": {\"command\": \"rm modules/hadoop/src/main/scala/Old.scala\", \"description\": \"x\"}}]}}\n"}], "check_unchanged": true}, "input": {"hook_event_name": "SubagentStop", "stop_hook_active": false, "agent_id": "a1", "agent_type": "hadoop-engineer", "agent_transcript_path": "@@FIXTURE@@/t.jsonl"}}
```

`git status --short` (observed): ` M .claude/agents/factory-engineer.md`, ` M .claude/hooks/guard-dangerous.sh`, ` M .claude/hooks/tests/cases.jsonl`, ` M .claude/hooks/verify-tests-ran.sh`, ` M CLAUDE.md`, ` M docs/agents.md`, `?? docs/agent-runs/phase-01/repair-05d-prompt.md` (the work order; not touched by me).

### ESCALATIONS
Per X-c6, none of these opens a new part. Each is either fixed in this run (noted) or proposed as a known limit for human-gate.md under Remaining risk.

X-d1. Known limit, not fixed. git configuration injected through environment variables (`GIT_CONFIG_COUNT`/`GIT_CONFIG_KEY_n`/`GIT_CONFIG_VALUE_n`, `GIT_CONFIG_GLOBAL` pointing at a /tmp file, `GIT_PAGER`, `GIT_EXTERNAL_DIFF`, `GIT_SSH_COMMAND`) can make an allowed git subcommand run another program, for example a pager that pushes. Aliases are covered by the allowlist. This case is not, and closing it would need new bypass inputs (E5). Proposed as known limit 5 (already written into docs/agents.md). Backstops: no git command is allowlisted for push or commit in settings.json, the deny rules `Bash(git push*)`, and the permission prompt.

X-d2. Please confirm D1, the GIT_ALLOWED allowlist. I went beyond "the subcommand must be a literal word" because E3 asks me to confirm that push and commit stay blocked "in every form". A literal alias word, or an alias defined outside the command, satisfies the literal-word rule. The list excludes `add`, `fetch`, `format-patch`, `archive`, `bundle`, `stash` (already P2) and every write or plumbing command. If the human wants a different list, it is a one-line change to GIT_ALLOWED and the matching docs bullet.

X-d3. Please confirm the floor invariant 2 reading. With X2, a subagent's stop is refused only for changes after its start, and read-only subagents always stop. I count invariant 2 as held: every change a subagent makes after it starts blocks its stop, whatever tool made it, and the main-thread Stop keeps the repository-wide refusal, so the session cannot complete while source is stale. This is stricter than the ratified Group 3 design, which saw only Write and Edit. I applied X2 as a ratified human decision, not as my own resolution. If the human reads the floor more strictly, the conflict is between X2 and the floor text in factory-engineer.md, and the human decides.

X-d4. CLAUDE.md is 191 lines (D11). Getting to about 150 would mean moving ratified sections (the Commands table, about 17 lines; the Decision 1 bullet, about 9 lines, which repeats docs/agents.md; and others) into docs/agents.md, which CLAUDE.md imports anyway. This is a restructuring with no change of meaning. I did not do it in this run. Proposed: record as a known item, or authorize it explicitly in a later ratified amendment.

X-d5. Please confirm D2. The E3 `$`/backtick check fires after the words git, terraform/tofu/terragrunt or aws wherever they appear, not only in command position. That is consistent with the existing P1, T1 and A1 scans and is fail closed. The cost is quoting-policy false blocks such as `grep -rn git $F`. Listed under false blocks.

X-d6. Unverified assumption D7: real subagent transcripts carry an ISO-8601 `timestamp` on each line. I could not open one, because ~/.claude/projects/**/subagents/ is outside the read roots (E6). If they carry none, every Bash-holding subagent falls back to the repository-wide check: fail closed and stricter, but noisier. Proposed: in the X-c7 closure review or the first Phase 2 subagent run, the human checks one SubagentStop that follows a stale change made elsewhere. No code change is proposed.

X-d7. Unverified assumption D10: the fix 8 wording (approval stored in settings.local.json `enabledMcpjsonServers`) relies on the reviewer's observation. I did not read settings.local.json.

X-d8. Known limit 7 (Bash arguments are checked by name, and a symlink with an innocuous name is resolved only for glob results) was found while writing the documentation. It is pre-existing, not fixed and not tested (E5). Creating such a link inside an agent's fence is itself caught, because the link source token is checked as a secret path. Only a symlink that already exists is a gap. Proposed as a known limit.

X-d9. Process (X-b7, informational): the part (d) hooks were enforced during this run. They blocked five of my commands: two quoting-policy X1 blocks (the word `eval` in heredoc text, and `|source` inside a grep regex), the recorded awk `$`-field X1 block, and one W4 caused by my own `$S` target error. A fifth attempt failed on an unavailable Grep tool, not on the guard. Each was resolved with the tool or form the guard advises. None touched a protected class. While validating, `py_compile` created .claude/hooks/tests/__pycache__, and I removed it.

X-d10. Fixed in this run (small, fail closed, in scope): the newline split is quote-aware (D5), because the literal "split on newlines" would have regressed quoted multi-line sed and commit text, and the union variant kept the NL-02 misread. Please confirm this reading of E-c2-4.

Ratification status: PROPOSED — NOT IN EFFECT