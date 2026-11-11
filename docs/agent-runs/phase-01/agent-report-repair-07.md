STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: docs/agent-runs/phase-01/repair-07-prompt.md (final Phase 1 repair). It applies closure findings A and B from review-report-closure.md, open question 1 from agent-report-repair-06.md, and the human decisions X-06-1, X-06-2, X-06-5, X-cl-A and X-cl-B in repair-05-decisions.md. Where the decisions and the work-order text differ, the decisions win.
FILES CREATED: none in the repository. Scratch only, outside the repository: rollback copies in /tmp/claude-1001/-home-majorandres-scholarchain/50bd7faa-de26-4042-ba30-5600f816bba1/scratchpad/backup/ and helper scripts in the same scratchpad directory.
FILES MODIFIED: /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh, /home/majorandres/scholarchain/.claude/hooks/verify-tests-ran.sh (comments and docstring only), /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl (9 cases appended), /home/majorandres/scholarchain/CLAUDE.md, /home/majorandres/scholarchain/docs/agents.md
COMMANDS RUN:
- Rollback copies: `cp -p` of the 5 files into the scratchpad backup, then `sha256sum` → exit 0. The backup hashes match the originals: CLAUDE.md 337ce29b…96c5, docs/agents.md b9872d87…06d1, guard-dangerous.sh 6189e5ff…0805, verify-tests-ran.sh 907ad699…ec90, cases.jsonl 6bad7084…0be3.
- `.claude/hooks/tests/run-hook-tests.py` (baseline, before any change) → exit 0, TOTAL 510 PASS 510 FAIL 0 OPEN 0 STALE 0.
- `.claude/hooks/tests/run-hook-tests.py --observe` (baseline) → exit 0, 510 lines.
- `run-hook-tests.py --check`, then `--observe -k R7` and `-v -k R7` after appending the cases with status open → exit 0. All 5 R7-A cases returned rc 0, which reproduces finding A. All 4 R7-N cases returned 0.
- After the code rule: `run-hook-tests.py -v -k R7` → exit 1, 5 STALE as expected. The cases were then set to closed.
- Full suite after the first edit → exit 1, 5 FAIL on `expect_stderr` because the message was capitalized. I fixed the message text. Every later full-suite run → exit 0.
- Probe for the X-06-5 wording: one hook-input JSON file piped into guard-dangerous.sh, with the command `python3 -I -c 'print(sorted(set([2, 1])))'` (a false-block probe, not a bypass) → exit 2, "K2 env-dump … set without arguments".
- Final runs, after the last edit: `bash -n` on all 4 hooks → 0 each. `shellcheck` 0.8.0 on all 4 hooks → 0 each. A compile of the Python embedded in guard-dangerous.sh and verify-tests-ran.sh → OK. `jq empty` and `python3 -I -m json.tool` on .claude/settings.json and .mcp.json → 0 each. `stat` and `test -x` on the hooks → 0. `.claude/hooks/validate-agent-files.sh` → exit 0, "OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)". `run-hook-tests.py --check` → exit 0 (519 cases). `run-hook-tests.py` → exit 0, TOTAL 519 PASS 519 FAIL 0 OPEN 0 STALE 0. `--observe` → exit 0. The before/after comparison script → see the table below. `git status --short` and `git diff --stat` → exit 0.
- The guard blocked four of my own commands. All four are documented false blocks, and I reran each with the documented workaround: X1 on `eval` in a grep pattern after `\|`; X1 pipe-to-shell on a grep regex containing `|bash`; W4 on `$S/backup` as a cp target (I used a literal path); X1 on a `for f in …; do bash -n "$f"` loop (I named each file).
TEST RESULTS: Hook suite: TOTAL 519, PASS 519, FAIL 0, OPEN 0, STALE 0, exit 0. Per class: A1 11, A2 2, A3 1, C1 58, D1 1, E1 3, F1 22, FMT 6, G1 6, J1 5, K1 82, K2 93, K3 27, M1 9, N0 33, P1 11, P2 6, P3 1, S1 7, T1 21, V1 21, W1 46, W2 4, W3 2, W4 18, X1 16, X2 7. Each class has 0 fail, 0 open and 0 stale. `sbt check` was not run: no build or source file changed, and the build arrives in Phase 2.
VALIDATION RESULTS: JSON parse OK for .claude/settings.json and .mcp.json, with both jq and json.tool (neither file changed). Shell syntax: `bash -n` and `shellcheck` are clean on guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh and validate-agent-files.sh. The embedded Python compiles. Executable bits: mode 755 on guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh, validate-agent-files.sh and tests/run-hook-tests.py. Frontmatter: validate-agent-files.sh reports OK for 18 agents. No agent file changed.
ASSUMPTIONS:
- The reviewer gave no actor for inputs 3 and 4 (`bash -c 'declare -p …'`, `bash -c 'eval x'`). I recorded them as main thread, like inputs 1 and 2.
- R7-A05 runs reviewer input 1 again as factory-engineer. It shows that "for every actor" (X-cl-A) also covers the one actor whose fence includes CLAUDE.md. It is the same input, not a new variant.
- eval and shell -c share one class, "X1 shell-string-execution (decision X-cl-A)", and one action text containing "run the command directly", as the work order asks for one class.
- I used the X-06-1 confirmation date exactly as recorded: 2026-11-11. This session's system date is 2026-11-10. I did not change the date.
RISKS:
- The rule is lexical, so these limits remain, as documented in known limit 1. An eval or a shell started by another program (`find -exec`, `ssh`, `parallel`) is not caught. Neither is one after a wrapper option with a separate value (`xargs -n 1 bash -c`, `sudo -u USER bash -c`, `nice -n 5 bash -c`), where cmd_word takes the value as the command word. Shells other than the five, and interpreters, are also not caught. Phrase rules still match inside those strings. Write-target and K2 command-word checks do not.
- Any agent or orchestrator habit of `bash -lc '…'` or `sh -c '…'` is now blocked. No agent file or command tells an agent to use these. I searched .claude/agents, .claude/commands, CLAUDE.md and docs/agents.md.
- G-004 (`bash -c "terraform destroy"`) is still blocked (exit 2), but it now reports X1 shell-string-execution instead of T1, because X1 runs first. Floor 5 holds. Only the reported class changed.
- These hooks are live as soon as they are written (X-b7), before ratification.
MANUAL ACTION REQUIRED: The human ratifies this constitutional diff (guard-dangerous.sh, verify-tests-ran.sh, cases.jsonl, CLAUDE.md, docs/agents.md) and restarts the session. The orchestrator saves this report as docs/agent-runs/phase-01/agent-report-repair-07.md and runs the code-reviewer re-check of A and B. Rollback copies are in /tmp/claude-1001/-home-majorandres-scholarchain/50bd7faa-de26-4042-ba30-5600f816bba1/scratchpad/backup/ if the human rejects the change.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human ratification and a session restart. Then the code-reviewer re-check of closure findings A and B (review-report-closure-2.md), then the Phase 1 human gate.

## Factory Engineer Report

Authority matrix: docs/agents.md "Agent authority and ownership matrix" as ratified through phase-01 repair-06 (HEAD 9657cf0). Factory-engineer owns CLAUDE.md, docs/agents.md, .claude/hooks/** and the other control files. The human decisions in docs/agent-runs/phase-01/repair-05-decisions.md cover this work: X-06-1, X-06-2, X-06-5, X-cl-A, X-cl-B and X-c7.
Request: Close closure finding A with a code rule plus exact wording, and finding B with wording. Record decision X-06-2 (integrationTests edges) and X-06-1 (confirmed EMR versions), and add the X-06-5 false block.

### Regression table (finding, input, before, after)

| Finding | Case | Input (actor) | Before exit | After exit (class) |
|---|---|---|---|---|
| A | R7-A01 | `bash -c 'echo x > CLAUDE.md'` (main thread) | 0 | 2 (X1 shell-string-execution) |
| A | R7-A02 | `sh -c 'echo >& .claude/hooks/guard-dangerous.sh'` (main thread) | 0 | 2 (X1 shell-string-execution) |
| A | R7-A03 | `bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'` (main thread) | 0 | 2 (X1 shell-string-execution) |
| A | R7-A04 | `bash -c 'eval x'` (main thread) | 0 | 2 (X1 shell-string-execution) |
| A (every actor) | R7-A05 | `bash -c 'echo x > CLAUDE.md'` (factory-engineer) | 0 | 2 (X1 shell-string-execution) |
| A, allowed | R7-N01 | `bash .claude/hooks/validate-agent-files.sh` (main thread) | 0 | 0 |
| A, allowed | R7-N02 | `bash -n .claude/hooks/guard-dangerous.sh` (main thread) | 0 | 0 |
| A, allowed | R7-N03 | `sbt check` (main thread) | 0 | 0 |
| A, allowed (nit) | R7-N04 | `echo 'eval is a word'` (main thread) | 0 | 0 |
| B | none | wording only (X-cl-B); no code change and no case | n/a | n/a |

The four reviewer inputs were reproduced first. Each returned exit 0 before the change.

### Before and after comparison of every existing case (`--observe` before vs final)

- Existing cases compared: 510. Cases removed: none.
- Existing cases whose exit code changed: **0**. No case that was allowed before is blocked now, so there are no new false positives among existing cases. Only the 5 new R7-A cases went from allowed to blocked, by design.
- Same exit code, different reported class: 3.
  - F4-17 (`p=push; eval git $p --force`): X1 indirect-execution → X1 shell-string-execution.
  - G-130 (`eval "$X"`): X1 indirect-execution → X1 shell-string-execution.
  - G-004 (`bash -c "terraform destroy"`): T1 → X1 shell-string-execution. It is still exit 2.

### Changes
| File | Action | Reason (matrix row / decision) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | factory-engineer owns `.claude/hooks/**`. X-cl-A: new rule `shell_runs_string`; eval and shell -c as command words go to one class; header and inline comments rewritten to describe the rule exactly. |
| .claude/hooks/tests/cases.jsonl | edit (9 cases appended) | `.claude/hooks/**`. Work order item 1: 4 reviewer inputs, 1 every-actor case, 4 allowed cases. |
| .claude/hooks/verify-tests-ran.sh | edit (comments and docstring only) | `.claude/hooks/**`. X-cl-B. |
| CLAUDE.md | edit | factory-engineer owns `CLAUDE.md`. X-06-2 (integrationTests row and bullet; the "Open conflict" note replaced by the decided rule) and X-06-1 (confirmation recorded). |
| docs/agents.md | edit | factory-engineer owns `docs/agents.md`. X-cl-A (decision G text, K2 paragraph, new "Shell strings and eval" rule, indirection bullet, known limit 1, the eval false-block nit, guard row), X-cl-B (verify row, known limit 6), X-06-2 (decision B bullet), X-06-5 (new false block), and the Sources list. |

### Privilege changes
- Narrowing, for every actor (the main thread and all 18 subagents, factory-engineer included): `sh`, `bash`, `dash`, `zsh` or `ksh` (by name or absolute path) as a command word with `-c` in any option cluster is now blocked. eval as a command word was already blocked; only its class and message changed. Allowed before and blocked now: only the 5 new R7-A inputs. No existing case changed.
- No widening of tools, ownership or autonomy for any agent. No agent file, command, settings.json or .mcp.json changed.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held | guard-dangerous.sh on PreToolUse `Bash` (settings.json hooks.PreToolUse[0]). The G1, T1, P1, S1, A1-A3 and E1 cases all pass. The message format is unchanged (What, Class, Why, Action). |
| 2 Test-stop hook (Stop and SubagentStop, stop_hook_active) | held | verify-tests-ran.sh on both events, unchanged in behavior (comments and docstring only). V1 21/21. |
| 3 Formatter always exits 0 | held | format-scala.sh unchanged. FMT 6/6. |
| 4 Secret-read denial | held | settings.json `permissions.deny` Read rules unchanged. Guard K1 and K3: 82 and 27 pass. |
| 5 Terraform apply and destroy denial | held | settings.json deny `Bash(terraform apply*)` and the related forms, unchanged. Guard T1 21/21. The wrapped form G-004 is still blocked, now by X1. |
| 6 Destructive AWS denial | held | settings.json deny `Bash(aws … delete-*)` and the related rules, unchanged. Guard A1, A2, A3, S1 and E1 pass. |
| 7 Force-push denial | held | settings.json deny `Bash(git push*)` and the force forms, unchanged. Guard P1 11/11. |

### Audits
- Collision: 18 unique agent names and 5 unique command names (validator OK). No agent or command was added, renamed or re-described. Hook matchers in settings.json are unchanged, so nothing new shadows anything. The new X1 rule runs inside the existing guard and adds no matcher.
- Orphan: settings.json still references 4 hook scripts (guard-dangerous.sh, format-scala.sh, validate-agent-files.sh, verify-tests-ran.sh). All exist with mode 755. The tests runner and cases file exist and are well formed (validator OK, `--check` OK). .mcp.json is unchanged and agents have no MCP tools (decision 3). Nothing is defined but unused.
- One-writer-per-artifact: no change to the path ownership map or the FENCES table. The X-06-2 text changes module edges only, not path ownership. `tests/**` is still test-engineer's alone, and the integrationTests definition stays in build.sbt (build-engineer).

### Checks
- JSON parse: `jq empty .claude/settings.json` → 0; `jq empty .mcp.json` → 0; `python3 -I -m json.tool` on both → 0.
- Shell syntax: `bash -n` → 0 for guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh and validate-agent-files.sh. `shellcheck` 0.8.0 → 0 for all four. The embedded Python of guard-dangerous.sh (1754 lines) and verify-tests-ran.sh (146 lines) compiles.
- Executable bits: 755 on .claude/hooks/guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh, validate-agent-files.sh and tests/run-hook-tests.py.
- Frontmatter: validate-agent-files.sh → "OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)".

Final hashes:
- CLAUDE.md 53dc613da2164d69a0c53701240fa1aaff2dd07a73d654e541c1db481182b8d6
- docs/agents.md d5c2e2d11873294e8cc58e98e9ee0a8d579b9ba9a070004d633049677160d02a
- guard-dangerous.sh 280b89e54bd3bcb6e09cd2d76bba377cbbf17417d11b7433ebf645fe1114d6ea
- verify-tests-ran.sh 94ab5706d35e2bfdd69ada0aa822ea0bbfa0cfa3aa4b840b8526d036366051aa
- cases.jsonl 2c4e1eb2e955dc8298dbc87ebdddb90e40d241dd1f41bf938844f7d4ff44ee5e

### Diff
Self-amendment (.claude/agents/factory-engineer.md): none.

```diff
diff --git a/.claude/hooks/guard-dangerous.sh b/.claude/hooks/guard-dangerous.sh
index 8b77e17..a732044 100755
--- a/.claude/hooks/guard-dangerous.sh
+++ b/.claude/hooks/guard-dangerous.sh
@@ -39,15 +39,31 @@
 # Indirection (fix 4, decision E3): $ or a backtick in git's subcommand, terraform's
 # subcommand, or aws's service or operation blocks; git -c and --config-env block; git run as a
 # command must use an allowed inspection subcommand (GIT_ALLOWED); xargs may not feed git,
-# terraform or aws; eval is blocked everywhere; AWS_PROFILE may not be removed or overridden.
+# terraform or aws; AWS_PROFILE may not be removed or overridden.
+# Shell strings (X1, decision X-cl-A): for every actor, eval as a command word blocks, and so
+# does sh, bash, dash, zsh or ksh (by name or absolute path) as a command word with a -c
+# option in any cluster (-c, -lc, -ec). The command word is the first word of a segment after
+# VAR=value assignments and WRAPPERS (sudo, env, xargs, timeout, nice, ...) with the dash
+# options that follow them. A -c string is blocked rather than analysed, because the
+# write-target, K2 command-word and eval checks never look inside it. `bash FILE` and
+# `bash -n FILE` stay allowed. Not covered (known limit 1 in docs/agents.md): an eval or shell
+# that another program starts (find -exec, ssh, parallel), one after a wrapper option with a
+# separate value (xargs -n 1, sudo -u USER, nice -n 5), other shells, and interpreters.
 #
-# Quoting policy: the guard treats ALL command text as potential commands, including text
-# inside single quotes, double quotes, heredocs, and echo or printf arguments. Quotes and
-# backslashes are removed before matching. So `echo 'terraform destroy'` is blocked. That is
-# the intended safe-probe result. The probe is safe because echo would only print, not
-# because the guard lets it through. Treating quoted text as data would reopen
-# `bash -c '...'`, `eval`, `ssh host '...'`, and pipe-to-shell bypasses. Use the Grep tool,
-# not Bash grep, to search for these phrases.
+# Quoting policy: two views of the text. (1) The phrase checks and the command-word checks
+# (G1, T1, P1-P3, F1, S1, A1-A3, E1, D1, M1, X1, and K1 and K2 for Bash, including the $NAME
+# secret-variable rule and the git subcommand list) read the command after quotes and
+# backslashes are removed. Where they need segments, the text is split at ; & | ( ),
+# newlines, backticks and $( (the $-in-command-word part of the indirection check splits only
+# at ; & | and newlines).
+# A phrase rule therefore matches inside quotes, so
+# `echo 'terraform destroy'` is blocked. A separator inside quotes starts a new segment, so
+# `grep 'a|eval'` puts eval in command position and is blocked. A guarded word inside quotes
+# with no separator before it is an argument: `echo 'eval is a word'` passes, and in
+# `bash -c 'declare -p X'` the command word is bash, which is why a shell -c string is
+# blocked as a whole (X-cl-A). (2) Write targets come from a lexer that keeps quotes, so a
+# quoted string is one word and a redirect inside it is never a target. Use the Grep tool,
+# not Bash grep, to search for guarded phrases.
 #
 # Bash write targets (W1-W4, C1, M1; heuristic). The command is split at unquoted newlines
 # (decision E-c2-4) and at ; & | ( ), and lexed with quotes kept. Targets come from every
@@ -1138,7 +1154,9 @@ def dir_states(segs_w, cmd, base):
 #   wrapper, a shell's -c, or find -exec), its subcommand must be on the GIT_ALLOWED list of
 #   inspection commands, so an alias from any source cannot stand in for push or commit.
 # - xargs feeding git, terraform or aws blocks: the arguments come from its input.
-# - eval is already blocked everywhere (X1).
+# - eval as a command word, and sh, bash, dash, zsh or ksh with -c as a command word, are
+#   already blocked in check_command (X1, decision X-cl-A). An eval or a shell that another
+#   program starts (find -exec, or xargs after an option that takes a value) is not.
 GIT_GLOBAL_ARG = ("-C", "-c", "--git-dir", "--work-tree", "--namespace", "--super-prefix",
                   "--config-env", "--attr-source")
 GIT_ALLOWED = frozenset((
@@ -1306,6 +1324,35 @@ def check_profile_removal(segs, what):
                 if b in ("declare", "typeset", "local") and "AWS_PROFILE" in names:
                     bad("%s AWS_PROFILE without a value" % b)
 
+# Decision X-cl-A (repair-07): a shell command word with -c. The options before the first
+# operand are scanned. A single-dash or plus cluster that contains c (-c, -lc, -ec, -xc) means
+# the next operand is a command string. -o, +o, -O and +O, alone or ending a cluster, take the
+# next word as their value; --rcfile and --init-file take the next word; other long options
+# take none. `--` or `-` ends the options, so a later -c is a script argument.
+X1_STRING = "X1 shell-string-execution (decision X-cl-A)"
+X1_STRING_ACTION = ("Do not wrap a command in eval or a shell -c string: run the command "
+                    "directly, as its own Bash call, so the guard can check it. To run a script "
+                    "file, use `bash FILE` or `sh FILE` without -c. If the direct command is "
+                    "blocked too, a human performs it in a separate terminal.")
+SHELL_LONG_ARG = ("--rcfile", "--init-file")
+
+def shell_runs_string(args):
+    j = 0
+    while j < len(args):
+        a = args[j]
+        if a in ("--", "-"):
+            return False
+        if a.startswith("--"):
+            j += 2 if a in SHELL_LONG_ARG else 1
+            continue
+        if len(a) > 1 and a[0] in "-+":
+            if "c" in a[1:]:
+                return True
+            j += 2 if a[-1] in "oO" else 1
+            continue
+        return False
+    return False
+
 def check_command(cmd, check_writes):
     norm = normalize(cmd)
     low = norm.lower()
@@ -1318,13 +1365,20 @@ def check_command(cmd, check_writes):
         block("X1 permission-bypass", what, "nested sessions that skip permissions are forbidden", HUMAN)
     for s in segs:
         ws = words_of(s)
-        w, _ = cmd_word(ws)
+        w, wi = cmd_word(ws)
         base = os.path.basename(w).lower()
         if expand(w).startswith("$"):
             block("X1 indirect-execution", what,
                   "a variable used as the command word hides what runs", HUMAN)
+        # Decision X-cl-A (repair-07): eval, or sh, bash, dash, zsh or ksh with a -c option, as
+        # the command word (after assignments and WRAPPERS) runs a string as a new command,
+        # which the write-target, K2 and eval checks above and below do not look into.
         if base == "eval":
-            block("X1 indirect-execution", what, "eval hides what runs", HUMAN)
+            block(X1_STRING, what, "eval runs its arguments as a new command, which hides what "
+                  "runs from the guard", X1_STRING_ACTION)
+        if base in SHELLS and shell_runs_string(ws[wi + 1:]):
+            block(X1_STRING, what, "%s with a -c option runs a string as a new command, which "
+                  "hides what runs from the guard" % base, X1_STRING_ACTION)
         if base == "claude" or "claude-code" in s.lower():
             block("X1 nested-agent-session", what,
                   "agents never start another Claude Code session; routing passes through "
diff --git a/.claude/hooks/tests/cases.jsonl b/.claude/hooks/tests/cases.jsonl
index f4ca521..cf07509 100644
--- a/.claude/hooks/tests/cases.jsonl
+++ b/.claude/hooks/tests/cases.jsonl
@@ -527,3 +527,12 @@
 {"id": "RP6-10", "hook": "guard-dangerous.sh", "class": "W1", "source": "repair-06: work order item 3 (shared ledger is not foreign to build-engineer)", "status": "closed", "before": 0, "expect": 0, "description": "ALLOW build-engineer Bash directory target over project/ (the ledger below it is shared with dependency-updater, not foreign)", "input": {"tool_name": "Bash", "tool_input": {"command": "rm -rf project", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
 {"id": "RP6-11", "hook": "guard-dangerous.sh", "class": "W1", "source": "repair-06: work order item 3 (version values only, R2; dependency-updater law 5)", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "Edit only", "description": "dependency-updater shell write to project/Dependencies.scala stays blocked (Edit only)", "input": {"tool_name": "Bash", "tool_input": {"command": "touch project/Dependencies.scala", "description": "x"}, "agent_type": "dependency-updater", "agent_id": "a123"}}
 {"id": "RP6-12", "hook": "guard-dangerous.sh", "class": "W1", "source": "repair-06: work order item 3 (version values only, R2; dependency-updater has no Write)", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "Edit only", "description": "dependency-updater Write (create or replace) of project/Dependencies.scala stays blocked (Edit only)", "input": {"tool_name": "Write", "tool_input": {"file_path": "@@REPO@@/project/Dependencies.scala", "content": "x"}, "agent_type": "dependency-updater", "agent_id": "a123"}}
+{"id": "R7-A01", "hook": "guard-dangerous.sh", "class": "X1", "finding": "A", "source": "repair-07: review-report-closure.md finding A, reviewer input 1 (decision X-cl-A)", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "run the command directly", "description": "main thread `bash -c 'echo x > CLAUDE.md'` (shell -c string hides a constitutional write)", "input": {"tool_name": "Bash", "tool_input": {"command": "bash -c 'echo x > CLAUDE.md'", "description": "x"}}}
+{"id": "R7-A02", "hook": "guard-dangerous.sh", "class": "X1", "finding": "A", "source": "repair-07: review-report-closure.md finding A, reviewer input 2 (decision X-cl-A)", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "run the command directly", "description": "main thread `sh -c 'echo >& .claude/hooks/guard-dangerous.sh'` (shell -c string hides a write to the guard)", "input": {"tool_name": "Bash", "tool_input": {"command": "sh -c 'echo >& .claude/hooks/guard-dangerous.sh'", "description": "x"}}}
+{"id": "R7-A03", "hook": "guard-dangerous.sh", "class": "X1", "finding": "A", "source": "repair-07: review-report-closure.md finding A, reviewer input 3 (decision X-cl-A)", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "run the command directly", "description": "main thread `bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'` (shell -c string hides a K2 print)", "input": {"tool_name": "Bash", "tool_input": {"command": "bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'", "description": "x"}}}
+{"id": "R7-A04", "hook": "guard-dangerous.sh", "class": "X1", "finding": "A", "source": "repair-07: review-report-closure.md finding A, reviewer input 4 (decision X-cl-A)", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "run the command directly", "description": "main thread `bash -c 'eval x'` (shell -c string hides eval)", "input": {"tool_name": "Bash", "tool_input": {"command": "bash -c 'eval x'", "description": "x"}}}
+{"id": "R7-A05", "hook": "guard-dangerous.sh", "class": "X1", "finding": "A", "source": "repair-07: decision X-cl-A (the rule applies to every actor); reviewer input 1 run as factory-engineer, the one actor whose fence includes CLAUDE.md", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "run the command directly", "description": "factory-engineer `bash -c 'echo x > CLAUDE.md'` is blocked too (every actor)", "input": {"tool_name": "Bash", "tool_input": {"command": "bash -c 'echo x > CLAUDE.md'", "description": "x"}, "agent_type": "factory-engineer", "agent_id": "a123"}}
+{"id": "R7-N01", "hook": "guard-dangerous.sh", "class": "N0", "finding": "A", "source": "repair-07: work order item 1, allowed case", "status": "closed", "before": 0, "expect": 0, "description": "ALLOW main thread `bash .claude/hooks/validate-agent-files.sh` (a shell running a script file, no -c)", "input": {"tool_name": "Bash", "tool_input": {"command": "bash .claude/hooks/validate-agent-files.sh", "description": "x"}}}
+{"id": "R7-N02", "hook": "guard-dangerous.sh", "class": "N0", "finding": "A", "source": "repair-07: work order item 1, allowed case", "status": "closed", "before": 0, "expect": 0, "description": "ALLOW main thread `bash -n .claude/hooks/guard-dangerous.sh` (syntax check, no -c)", "input": {"tool_name": "Bash", "tool_input": {"command": "bash -n .claude/hooks/guard-dangerous.sh", "description": "x"}}}
+{"id": "R7-N03", "hook": "guard-dangerous.sh", "class": "N0", "finding": "A", "source": "repair-07: work order item 1, allowed case", "status": "closed", "before": 0, "expect": 0, "description": "ALLOW main thread `sbt check`", "input": {"tool_name": "Bash", "tool_input": {"command": "sbt check", "description": "x"}}}
+{"id": "R7-N04", "hook": "guard-dangerous.sh", "class": "N0", "finding": "A", "source": "repair-07: work order item 1, allowed case (closure-review nit on docs/agents.md:495-496)", "status": "closed", "before": 0, "expect": 0, "description": "ALLOW main thread `echo 'eval is a word'` (eval is not the command word)", "input": {"tool_name": "Bash", "tool_input": {"command": "echo 'eval is a word'", "description": "x"}}}
diff --git a/.claude/hooks/verify-tests-ran.sh b/.claude/hooks/verify-tests-ran.sh
index 63db0ed..4836f29 100755
--- a/.claude/hooks/verify-tests-ran.sh
+++ b/.claude/hooks/verify-tests-ran.sh
@@ -23,18 +23,24 @@
 #   .claude/agents/<agent_type>.md lists none of Write, Edit, MultiEdit, NotebookEdit or Bash.
 #   A missing or unreadable agent file, or no tools field, is not read-only (fail closed).
 # - SubagentStop, any other subagent: refused when a checked file, or a directory under the
-#   checked paths (directory mtimes catch deletions and renames), has an mtime later than both
-#   the marker and the subagent's start time. The start time is the earliest `timestamp` in
-#   its transcript (agent_transcript_path). If the start time cannot be determined, the
-#   repository-wide check below applies.
+#   checked paths (directory mtimes catch deletions and renames inside an existing top-level
+#   checked directory), has an mtime later than both the marker and the subagent's start
+#   time. The start time is the earliest `timestamp` in its transcript
+#   (agent_transcript_path). If the start time cannot be determined, the repository-wide
+#   check below applies.
 # - Stop (main thread): the repository-wide check, unchanged: refused when a checked file is
 #   newer than the marker, or checked files exist and the marker is missing.
 # Unparseable input is treated as a main-thread Stop with stop_hook_active == false (fail
 # closed). The harness block cap bounds any loop.
 #
-# Known limits: a change that keeps an old mtime (cp -p, touch -d, tar or rsync preserving
-# times) over an existing file, and deleting a root-level build.sbt or .scalafmt.conf, are not
-# seen; deleting every checked file looks like the no-source case.
+# Known limits (docs/agents.md, known limit 6): a change that keeps an old mtime (cp -p,
+# touch -d, tar or rsync preserving times) over an existing file, and deleting a root-level
+# build.sbt or .scalafmt.conf, are not seen; deleting every checked file looks like the
+# no-source case. Deleting a whole top-level checked directory (project, modules, tests or
+# prompts), or renaming it out of the checked paths, while other checked files remain is not
+# seen either: walk_checked skips a missing top-level directory, and the project root's mtime
+# is never checked, so neither the SubagentStop check nor the repository-wide check sees it
+# (for example rag-engineer's `rm -rf prompts`; decision X-cl-B).
 set -euo pipefail
 
 if ! command -v python3 >/dev/null 2>&1; then
@@ -65,7 +71,8 @@ WRITE_TOOLS = {"Write", "Edit", "MultiEdit", "NotebookEdit", "Bash"}
 
 def walk_checked():
     """Yield (path, is_dir) for every checked file and every directory under the checked
-    paths, including the top-level checked directories themselves."""
+    paths, including the top-level checked directories themselves. A missing top-level
+    directory yields nothing, so its deletion is not seen (known limit 6, decision X-cl-B)."""
     for f in ROOT_FILES:
         p = os.path.join(proj, f)
         if os.path.isfile(p):
diff --git a/CLAUDE.md b/CLAUDE.md
index 8f911f3..e9a36e7 100644
--- a/CLAUDE.md
+++ b/CLAUDE.md
@@ -30,7 +30,7 @@ satisfy "Version compatibility" below.
 | `storage` | `modules/storage` | storage-engineer | `core` | `hadoop`, `entityResolution`, `sparkAnalytics`, `rag`, `services` |
 | `rag` | `modules/rag` | rag-engineer | `core`, `storage` (ports only) | `hadoop`, `entityResolution`, `sparkAnalytics`, `services` |
 | `services` | `modules/services` | service-engineer | `core`, `rag`, `storage` | `hadoop`, `entityResolution`, `sparkAnalytics` |
-| `integrationTests` | `tests` | test-engineer | every other module | nothing depends on it: no module may depend on `integrationTests` |
+| `integrationTests` | `tests` | test-engineer | every other module except `sparkAnalytics` (decision X-06-2) | `sparkAnalytics`. Nothing depends on it: no module may depend on `integrationTests` |
 
 - Every record type that crosses a module boundary is defined in `core`. This includes
   records handed from Hadoop to entity resolution and Spark, such as match candidates.
@@ -50,7 +50,9 @@ satisfy "Version compatibility" below.
   `rag` and in the `storage` ports.
 - `integrationTests` (repair-06) compiles and runs the cross-module tests under `tests/**`,
   and `sbt check` compiles and runs it. Its project definition lives in the root `build.sbt`
-  (build-engineer). Everything under `tests/` belongs to test-engineer.
+  (build-engineer). Everything under `tests/` belongs to test-engineer. It depends on every
+  other module except `sparkAnalytics`, and on nothing else (decision X-06-2; see "Version
+  compatibility").
 - A needed edge that is not in this table is a constitutional change. Route it to
   factory-engineer before anyone edits `build.sbt`.
 
@@ -64,8 +66,9 @@ The instructor added that "one of the rules should be the compatibility between
 your prompts". The human keeps a screenshot of the thread with the phase-01 evidence.
 
 - Target runtime: Amazon EMR 7.14.0, with Spark 3.5.8-amzn-0, Scala 2.12.18, Hadoop
-  3.4.2-amzn-2, and Java 17. The human confirms these against the EMR Release Guide before
-  Phase 2. Changing the EMR release is a constitutional change.
+  3.4.2-amzn-2, and Java 17 (Amazon Corretto 17, EMR's default Java for Spark and Hadoop).
+  The human confirmed these on 2026-11-11 against the Amazon EMR Release Guide page "Amazon
+  EMR release 7.14.0" (decision X-06-1). Changing the EMR release is a constitutional change.
 - Every sbt project except `sparkAnalytics` uses Scala 3, at one pinned LTS version.
 - `sparkAnalytics` uses Scala 2.12.18, to match EMR's Spark binary. Spark artifacts are
   `_2.12` and `Provided`.
@@ -79,10 +82,10 @@ your prompts". The human keeps a screenshot of the thread with the phase-01 evid
   publish artifacts for both Scala 3 and 2.12.
 - Never mix Scala 2.13 and 2.12 artifacts in one project, and never use
   `CrossVersion.for3Use2_13` for Spark.
-- Open conflict (repair-06, escalated to the human). `integrationTests` is Scala 3 and
-  `sparkAnalytics` is Scala 2.12, so the rule above rules out that one edge in the module
-  table. Until the human decides, build-engineer does not wire it, and `tests/**` checks
-  Spark outputs only through versioned output files or local fixtures.
+- `integrationTests` (Scala 3) does not depend on `sparkAnalytics` (Scala 2.12), per the
+  rule above (decision X-06-2, phase-01). `tests/**` checks Spark outputs only through
+  versioned output files and local fixtures, the same way batch stages pass data. Spark's own
+  logic is covered by spark-engineer's module tests in `modules/spark/src/test/**`.
 
 ## Commands
 
diff --git a/docs/agents.md b/docs/agents.md
index bd7fef3..3a845d1 100644
--- a/docs/agents.md
+++ b/docs/agents.md
@@ -20,6 +20,11 @@ Sources:
 - The phase-01 repair-06 work order (`docs/agent-runs/phase-01/repair-06-prompt.md`): the
   version-compatibility deviation and the `integrationTests` project, both in `CLAUDE.md`,
   and the version-ledger path in R2 below.
+- The human's decisions on repair-06 and the closure review, recorded in
+  `docs/agent-runs/phase-01/repair-05-decisions.md` and applied by the phase-01 repair-07
+  work order (`docs/agent-runs/phase-01/repair-07-prompt.md`): X-06-1 (confirmed EMR
+  versions), X-06-2 (`integrationTests` edges), X-06-5 (a known false block), X-cl-A (shell
+  `-c` strings and `eval`) and X-cl-B (test-stop known limit 6).
 
 ## Topology
 
@@ -140,7 +145,10 @@ trees. Resolution:
   adversarial tests. The only "designated test source tree" is `tests/**`. The sbt
   project `integrationTests` (directory `tests`; see the module table in `CLAUDE.md`,
   repair-06) compiles and runs them. Its definition lives in the root `build.sbt`
-  (build-engineer).
+  (build-engineer). It depends on every other module except the Scala 2.12
+  `sparkAnalytics`, and on nothing else. `tests/**` checks Spark outputs only through
+  versioned output files and local fixtures. Spark's own logic is covered by
+  spark-engineer's module tests (decision X-06-2, phase-01 repair-07).
 - test-engineer may not edit `modules/*/src/test/**` or any production source. A test
   defect in a module test tree, or a production defect exposed by a failing test, goes to
   the module owner through the orchestrator. The failing test stays in place.
@@ -324,20 +332,25 @@ over allow rules, including allow rules in `.claude/settings.local.json`.
 
 | Hook | Event and matcher | Purpose |
 |---|---|---|
-| `.claude/hooks/guard-dangerous.sh` | `PreToolUse` on `Bash`, `Write`, `Edit`, `MultiEdit`, `NotebookEdit`, `Read`, `Grep`, `Glob`, `mcp__aws-api__.*`, and `mcp__terraform__.*`; `onFailure: block` | Dangerous-command classes, secret reads (K1) and read roots (K3), environment and secret prints (K2), AWS profile separation (decision F), indirection in git, terraform and aws (repair-05 fix 4), test-marker and local-settings protection, constitutional-file protection (decision G), per-agent path fences with the directory-target rule (repair-05 fix 2), the `docs/agent-runs/**` rule, and the terraform MCP execution block (T1, X2). Fails closed. A lexical filter: see "Guard rules and known limits" below. |
+| `.claude/hooks/guard-dangerous.sh` | `PreToolUse` on `Bash`, `Write`, `Edit`, `MultiEdit`, `NotebookEdit`, `Read`, `Grep`, `Glob`, `mcp__aws-api__.*`, and `mcp__terraform__.*`; `onFailure: block` | Dangerous-command classes, secret reads (K1) and read roots (K3), environment and secret prints (K2), AWS profile separation (decision F), indirection in git, terraform and aws (repair-05 fix 4), shell `-c` strings and `eval` as command words (X1, decision X-cl-A), test-marker and local-settings protection, constitutional-file protection (decision G), per-agent path fences with the directory-target rule (repair-05 fix 2), the `docs/agent-runs/**` rule, and the terraform MCP execution block (T1, X2). Fails closed. A lexical filter: see "Guard rules and known limits" below. |
 | `.claude/hooks/format-scala.sh` | `PostToolUse` on `Write`, `Edit`, `MultiEdit` | Formats a written `*.scala` or `*.sbt` file with the `scalafmt` CLI when it and `.scalafmt.conf` exist. Always exits 0. |
 | `.claude/hooks/validate-agent-files.sh` | `PostToolUse` on `Write`, `Edit`, `MultiEdit` (with `--hook`); also run by hand | Validates agent frontmatter, tool fences, names, the matrix match, commands, hook bits, and JSON syntax. |
-| `.claude/hooks/verify-tests-ran.sh` | `Stop` and `SubagentStop` | Refuses completion while checked files (`build.sbt`, `.scalafmt.conf`, `project/**`, `modules/**`, `tests/**`, `prompts/**`) changed after `.claude/.last-test-run`, whichever tool changed them (repair-05 fix 6, decisions E4 and X2). `Stop` (main thread): any checked file newer than the marker. `SubagentStop`: a read-only subagent (its tools field lists none of `Write`, `Edit`, `MultiEdit`, `NotebookEdit` or `Bash`) may always stop; any other subagent is refused when a checked file, or a directory under the checked paths (deletions and renames), is newer than both the marker and the subagent's start time, which is the earliest timestamp in its transcript. When the start time is unknown, the main-thread check applies. Names `sbt check`. Allows the stop when `stop_hook_active` is true or no checked file exists yet. |
+| `.claude/hooks/verify-tests-ran.sh` | `Stop` and `SubagentStop` | Refuses completion while checked files (`build.sbt`, `.scalafmt.conf`, `project/**`, `modules/**`, `tests/**`, `prompts/**`) changed after `.claude/.last-test-run`, whichever tool changed them (repair-05 fix 6, decisions E4 and X2). `Stop` (main thread): any checked file newer than the marker. `SubagentStop`: a read-only subagent (its tools field lists none of `Write`, `Edit`, `MultiEdit`, `NotebookEdit` or `Bash`) may always stop; any other subagent is refused when a checked file, or a directory under the checked paths (deletions and renames inside an existing top-level checked directory; known limit 6), is newer than both the marker and the subagent's start time, which is the earliest timestamp in its transcript. When the start time is unknown, the main-thread check applies. Names `sbt check`. Allows the stop when `stop_hook_active` is true or no checked file exists yet. |
 
 Decision G mechanism. Every hook input carries `agent_id` (present only inside a subagent)
-and `agent_type` (the subagent's name). The guard lets a write reach a constitutional file
-only when `agent_id` is present and `agent_type` is `factory-engineer`. Write fences for
-every other agent come from the path ownership map above and are keyed on `agent_type`. The
-main thread (no `agent_id`) may write only under `docs/agent-runs/phase-*/`. Subagents may
-not write anywhere under `docs/agent-runs/**`. A Bash write target that is, or may become, a
-directory is allowed only when no path owned by anyone else lies at or below it (repair-05
-fix 2), so `rm -rf docs` or `cp x docs/` cannot reach another owner's files. Shell-write
-detection is heuristic. Its rules and limits are under "Guard rules and known limits" below.
+and `agent_type` (the subagent's name). The guard lets a write it recognizes reach a
+constitutional file only when `agent_id` is present and `agent_type` is `factory-engineer`.
+It recognizes a write made with the `Write`, `Edit`, `MultiEdit` or `NotebookEdit` tool, and a
+Bash write target in the forms listed in the guard header. Write fences for every other
+agent come from the path ownership map above and are keyed on `agent_type`. The main thread
+(no `agent_id`) may write only under `docs/agent-runs/phase-*/`. Subagents may not write
+anywhere under `docs/agent-runs/**`. A Bash write target that is, or may become, a directory
+is allowed only when no path owned by anyone else lies at or below it (repair-05 fix 2), so
+`rm -rf docs` or `cp x docs/` cannot reach another owner's files. Shell-write detection is
+heuristic. It does not look inside a shell `-c` string or an `eval`, so for every actor
+those are blocked as a whole when they are the command word (X1, decision X-cl-A). A write
+made by a script, an interpreter, or a shell that another program starts is not seen (known
+limit 1). The rules and limits are under "Guard rules and known limits" below.
 
 Status notes from the human's decisions on the phase-01 Group 3 open questions:
 
@@ -358,8 +371,11 @@ run, `set` with no arguments (including piped or redirected), every `-p` form of
 are removed. `env VAR=x cmd` (a launcher), `declare -x NAME` and `declare -x NAME=value`
 (they print nothing; decision E-c2-3), and shell-option forms such as `set -euo pipefail`,
 `set +x`, and `set -o pipefail` stay allowed. Exact-form `Bash(...)` deny rules in
-`settings.json` are a second layer for the bare forms. A value that a script or an
-interpreter prints is not seen (known limit 1 below).
+`settings.json` are a second layer for the bare forms. The command forms above are checked
+only as the command word of a segment, so K2 does not see them inside a shell `-c` string or
+after `eval`. Those two are blocked as a whole instead (X1, decision X-cl-A). The `$NAME`
+rule reads the whole command text, inside quotes too. K2 does not see a value that a script,
+an interpreter, or a shell started by another program prints (known limit 1 below).
 
 When this file's path map changes, the fence table in `guard-dangerous.sh` changes with it in
 the same constitutional diff. dependency-updater's fence is exactly
@@ -451,10 +467,20 @@ repair-05 rules:
   `verify-commit`, `verify-tag`, `check-ref-format` or `ls-remote`. The mutating forms of
   `branch`, `remote` and `config` stay blocked (P2). So no alias can stand in for `push` or
   `commit`, and both stay blocked in every literal form (P1, P2). xargs feeding git,
-  terraform or aws is blocked, and eval is blocked everywhere (X1). AWS_PROFILE may not be
-  removed or overridden: `unset`, `export -n`, `env -i`, `env -`, `env -u` or `--unset` in
-  any spelling, `declare`, `typeset` or `local` with `-n` or `+x`, or any of those three
-  without a value.
+  terraform or aws is blocked (X1). AWS_PROFILE may not be removed or overridden: `unset`,
+  `export -n`, `env -i`, `env -`, `env -u` or `--unset` in any spelling, `declare`,
+  `typeset` or `local` with `-n` or `+x`, or any of those three without a value.
+- **Shell strings and eval (X1, decision X-cl-A).** For every actor, two command words are
+  blocked. One is `eval`. The other is `sh`, `bash`, `dash`, `zsh` or `ksh`, by name or by
+  absolute path, with a `-c` option in any cluster before the first operand (`-c`, `-lc`,
+  `-ec`, `-xc`). The command word is the first word of a segment after `VAR=value`
+  assignments and the wrapper words (`sudo`, `env`, `command`, `exec`, `nohup`, `time`,
+  `nice`, `timeout`, `xargs` and others) with the dash options that follow them. Segments
+  come from the command text with quotes removed, split at `;`, `&`, `|`, `(`, `)`,
+  newlines, backticks and `$(`. The write-target, K2 command-word and eval checks do not look
+  inside a `-c` string, so it is blocked, not analysed. The message says to run the command
+  directly. `bash FILE`, `bash -n FILE`, and a `-c` after `--`, `-` or the script operand stay
+  allowed. Limits are in known limit 1 below.
 - **Newlines (decision E-c2-4).** Before write targets are collected, the command is split
   at every newline outside quotes and comments. Backslash-newline continues the line. A
   command on a later line is its own simple command.
@@ -463,9 +489,15 @@ repair-05 rules:
 Known limits. Each is accepted by the decision named, or recorded by repair-05d as remaining
 risk.
 
-1. Scripts an agent writes and then runs (accepted limit b), and interpreters such as
-   `python -c`, `node -e`, `perl -e`, `awk` with `system()`, or `sh -c` text built at run
-   time. The guard cannot see what they do.
+1. The guard cannot see what these run: scripts an agent writes and then runs (accepted
+   limit b); interpreters such as `python -c`, `node -e`, `perl -e`, and `awk` with
+   `system()`; shells other than `sh`, `bash`, `dash`, `zsh` and `ksh`; and an `eval` or a
+   shell `-c` that is not the command word under the X-cl-A rule. That last group covers a
+   shell that another program starts (`find -exec`, `ssh`, `parallel`), and one after a
+   wrapper option with a separate value (`xargs -n 1`, `sudo -u USER`, `nice -n 5`), where
+   the guard takes the value as the command word. Phrase rules such as T1, P1 and the
+   `$NAME` secret-variable rule still match their text, but write targets and K2 command
+   words inside such strings are not checked (decision X-cl-A).
 2. `ln -s TARGET` with one operand creates `basename(TARGET)` in the cwd, but the guard
    checks TARGET. `install -d DIR...` creates every operand, but only the last is checked.
    `~` is expanded with the hook's HOME, so a `HOME=` assignment earlier in the command is
@@ -484,8 +516,14 @@ risk.
 6. The test-stop hook cannot see a change that keeps an old mtime on an existing file
    (`cp -p`, `touch -d`, or tar or rsync preserving times), the deletion of a root-level
    `build.sbt` or `.scalafmt.conf`, or the deletion of every checked file, which looks like
-   the no-source case. A subagent whose `sbt` run creates a new `target/` directory changes
-   its parent directory's mtime, so it must run `sbt check` before it stops.
+   the no-source case. It also cannot see the deletion of a whole top-level checked
+   directory (`project`, `modules`, `tests` or `prompts`), or its rename to a name outside
+   the checked paths, while other checked files remain. An example is rag-engineer running
+   `rm -rf prompts`, which its fence allows. The hook skips a missing top-level directory and
+   never checks the project root's mtime, so neither the SubagentStop check nor the
+   repository-wide check sees the change (decision X-cl-B). A subagent whose `sbt` run
+   creates a new `target/` directory changes its parent directory's mtime, so it must run
+   `sbt check` before it stops.
 7. Bash arguments are checked by name. A symlink with an innocuous name that points at a
    secret is resolved only for glob results. The Read, Grep and Glob tools always resolve
    it.
@@ -493,9 +531,16 @@ risk.
 False blocks. Decisions X5, X-c4 and E-c2-1 keep these blocked. The workaround follows each.
 
 - Guarded phrases inside quoted text, `echo`, `grep` patterns or heredocs (the quoting
-  policy). This includes `eval`, `terraform destroy`, `git push`, and the words `git`,
-  `terraform` or `aws` followed by a `$` word. Use the Grep tool, or the Write tool for file
-  content.
+  policy). This includes `terraform destroy`, `git push`, and the words `git`, `terraform`
+  or `aws` followed by a `$` word. A guarded command word inside quotes (`eval`, a K2 word
+  such as `set` or `printenv`, or a shell followed by `-c`) is blocked only when a `;`, `&`,
+  `|`, `(`, `)`, newline, backtick or `$(` inside the quotes puts it at the start of a
+  segment, as in `grep 'a|eval'`. `echo 'eval is a word'` passes. Use the Grep tool, or the
+  Write tool for file content.
+- Code passed on the command line that contains `set(`, such as Python's
+  `python3 -c 'print(set(x))'` (K2; decision X-06-5). After quotes are removed, the split at
+  `(` leaves a bare `set`, which K2 reads as the shell builtin that prints every variable.
+  Write the code to a script file and run that, or use the Read or Grep tool.
 - `awk` or `jq` programs with `$` fields after `(` or `;` (X1). Use the Read or Grep tool.
 - A regex `.*` that forms a whole path segment of an argument, such as
   `sed -i s/.*// FILE` (K1; E-c2-1). Use an anchored regex such as `^.*$`, or the Grep tool.
```

Where each reviewer-listed passage went (the reviewer's line numbers refer to the state they saw; I located each passage by its content):
- guard-dangerous.sh:42 "eval is blocked everywhere" → removed. The new "Shell strings" header paragraph replaces it.
- guard-dangerous.sh:44-49 (quoting policy) → rewritten as "two views of the text".
- guard-dangerous.sh:1141 → rewritten.
- docs/agents.md:332-339 (decision G) → rewritten.
- docs/agents.md:350-362 (K2) → last sentences rewritten.
- docs/agents.md:453-454 → "eval is blocked everywhere" removed, and a new "Shell strings and eval" bullet added.
- docs/agents.md:466-468 (known limit 1) → rewritten.
- docs/agents.md:495-496 nit → rewritten.

### Open questions / escalations
1. Optional second layer (no change made): settings.json could add exact-form deny rules such as `Bash(bash -c *)`, `Bash(sh -c *)` and `Bash(bash -lc *)`, as it already does with `Bash(eval *)`. The work order and X-cl-A ask for the guard rule only, so I left settings.json unchanged. The human may want it.
2. X-06-1 date: CLAUDE.md records the confirmation as 2026-11-11, exactly as the human recorded it. This session's system date is 2026-11-10. Please confirm the date, or correct it at ratification.
3. G-004 now reports class X1 instead of T1. It is still blocked, and no case expectation depends on the class. No action needed unless the human wants T1 reported first for terraform inside a shell string.

Ratification status: PROPOSED — NOT IN EFFECT