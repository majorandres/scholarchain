## Phase-01 closure re-check after repair-07: findings A and B

**Overall verdict: APPROVE.** Both findings are closed.

I traced the reviewer's original inputs by reading the code in the current working tree. I have no shell, so I ran none of them. Test counts below are taken from the repair-07 report and are reported, not observed. As X-c7 requires, I did not look for new bypass variants. The CLAUDE.md changes in the same diff (X-06-1 and X-06-2) are outside this re-check, and I did not review them.

### Finding A (MAJOR at closure): CLOSED

**Code rule (X-cl-A).** The rule is in `/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh`:
- **Where it runs:** in the first per-segment loop of `check_command` (:1366-1381), which `main()` calls for every Bash call (:1812). No `allow()` comes before it.
- **How it finds the command word:** `cmd_word` (:667-681) skips `VAR=value` assignments and `WRAPPERS` (:657-659), plus the dash options that follow each wrapper. `base` is the lowercased basename, so an absolute path such as `/bin/bash` counts.
- **What it blocks:**
  - `base == "eval"` (:1376-1378).
  - `base in SHELLS` (:1170, which lists sh, bash, zsh, dash and ksh) when `shell_runs_string` returns true (:1379-1381). `shell_runs_string` (:1339-1354) returns true for any `-` or `+` cluster that contains `c`. It skips the value after `-o`, `-O`, `+o` and `+O`, and after `--rcfile` and `--init-file`. It stops at `--`, at `-`, or at the first operand.
- **Who it applies to:** every actor. Nothing in the rule depends on `agent_type`.

**Re-trace of the original inputs** (`normalize` at :647-650 removes quotes; `segments` at :652-655 splits the text):

| Input | Trace | Result |
|---|---|---|
| main thread `bash -c 'echo x > CLAUDE.md'` | One segment. The words are `bash -c echo x > CLAUDE.md`, the command word is `bash`, and `-c` contains `c`. | Blocked, X1 shell-string-execution (:1379) |
| `sh -c 'echo >& .claude/hooks/guard-dangerous.sh'` | `SEP_RE` splits at the `&`, so the first segment is `sh -c echo >`. The command word is `sh`, followed by `-c`. | Blocked (:1379), on the first segment |
| `bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'` | The command word is `bash`, followed by `-c`. | Blocked (:1379) |
| `bash -c 'eval x'` | The command word is `bash`, followed by `-c`. | Blocked (:1379) |

The test cases match these inputs:
- R7-A01 to R7-A04 (cases.jsonl:530-533) encode the four inputs with `expect` 2 and `before` 0.
- R7-A05 (:534) runs input 1 as factory-engineer.
- R7-N01 to R7-N04 (:535-538) are allowed cases. Each traces to exit 0 under the new rule:
  - `bash FILE` and `bash -n FILE`: `-n` contains no `c`, and the next word is an operand, so `shell_runs_string` returns false.
  - `sbt check`: not a shell or eval command word.
  - `echo 'eval is a word'`: the command word is `echo`. No other eval check remains in the file.

**Text accuracy.** Each passage the closure review cited is rewritten and matches the code:
- **Guard header :43-51.** The new "Shell strings" paragraph describes the rule exactly: command words, wrappers, clusters, and that `bash FILE` and `bash -n FILE` stay allowed. It names the remaining limits: a shell started by another program (find -exec, ssh, parallel); a shell after a wrapper option with a separate value (xargs -n 1, sudo -u USER, nice -n 5), where `cmd_word` takes the value as the command word (:677-678); other shells; and interpreters.
- **Guard header :53-66.** The old claim that "ALL command text is treated as commands ... would reopen `bash -c`" is gone. The new quoting policy matches `normalize`, `segments` and the write lexer, which keeps quotes.
- **Inline comment :1157-1159.** "eval is blocked everywhere" is gone. The new text says eval and shell `-c` are blocked as command words, and that a shell started by find -exec, or by xargs after an option that takes a value, is not.
- **Searches for leftover claims.** I searched `.claude/`, CLAUDE.md and docs/agents.md for "blocked everywhere", "reopen", "treated as command" and "built at run time". None is left.
- **docs/agents.md:**
  - :335, the guard row, adds the X-cl-A class.
  - :340-353, the decision G text, now limits the claim to writes the guard recognizes. It says `-c` strings and `eval` are blocked as command words, and refers unseen writes to known limit 1.
  - :374-378, the K2 paragraph, says K2's command forms are checked only as command words, that `-c` and eval are blocked as a whole, and that the `$NAME` rule reads the whole command text.
  - :469-470, the indirection bullet: "eval is blocked everywhere" is removed.
  - :473-483, the new rule bullet, matches `shell_runs_string`, including the `--`, `-` and script-operand stops.
  - :492-500, known limit 1, names shells started by another program, wrapper options that take a value, other shells, and interpreters. It also says phrase rules still match inside the string while write targets and K2 command words are not checked. That is correct: the write lexer keeps quotes, and K2's command-word check only sees the first word.
  - :533-539, the false-block entry, now correctly says `eval` inside quotes is blocked only when a separator puts it in command position. This fixes the closure nit.

**Non-blocking observations.** These are not findings. Neither overclaims protection.
1. docs/agents.md:374-376 says "the command forms above are checked only as the command word". Two items in that list are actually checked in the whole text, so they are also seen inside a `-c` string: `/proc/*/environ` (:722) and `${!` (:726). The text understates coverage.
2. docs/agents.md:535-538 says a quoted guarded word is falsely blocked "only when" a separator inside the quotes starts a segment. A quoted string directly after a wrapper is also blocked, for example `sudo 'eval x'`, because the quotes are removed before `cmd_word` runs. This is an unlisted false block, not a gap in protection.
3. The inline comment at guard-dangerous.sh:1375 refers to "eval checks above and below". The only eval check is the one at :1376.

### Finding B (MINOR at closure): CLOSED

- **Code unchanged, as X-cl-B requires.** In `/home/majorandres/scholarchain/.claude/hooks/verify-tests-ran.sh`, `walk_checked` (:72-88) still skips a missing top-level directory (:82-83) and never yields the project root. The SubagentStop branch (:162-184) and the repository-wide branch (:186-197) behave as they did at closure.
- **Re-trace of the original input.** rag-engineer runs `rm -rf prompts` while other checked files remain. `prompts` produces no entries, and `modules/**` and the other entries keep their old mtimes, so `changed` is empty and the stop is allowed (:180-181). This is now documented as a known limit.
- **Text accuracy:**
  - verify-tests-ran.sh:25-27 narrows the directory-mtime claim to deletions and renames inside an existing top-level checked directory, which is what :84-86 does.
  - verify-tests-ran.sh:36-43 states the limit, its cause (a skipped missing directory, and the root mtime is never checked), and the `rm -rf prompts` example.
  - The `walk_checked` docstring (:73-75) says the same.
  - docs/agents.md:338 (the verify row) carries the same narrowing.
  - docs/agents.md:519-524 (known limit 6) adds deleting a whole top-level checked directory, or renaming it out of the checked paths, while other checked files remain. This is accurate: a rename into another checked tree would change that tree's directory mtime and be caught, and the limit correctly excludes that case.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity (CRITICAL/MAJOR/MINOR) | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| none | | | | | | Closure findings A and B were re-traced and are closed. The three observations above are understatements, not verified defects against the X-cl-A or X-cl-B criteria. |

FINDINGS BY OWNER
none

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: docs/agent-runs/phase-01/repair-07-prompt.md, follow-up section: a read-only re-check of closure findings A and B (decisions X-cl-A, X-cl-B, X-c7).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. Per agent-report-repair-07.md, the hook suite gave TOTAL 519, PASS 519, FAIL 0, OPEN 0, STALE 0 (X1 16, N0 33, V1 21). validate-agent-files.sh gave "OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)". `bash -n` and shellcheck returned 0 on all four hooks. The report says no existing case changed its exit code. I did not verify that claim.
VALIDATION RESULTS: Static trace only. I read guard-dangerous.sh :1-90, :640-750, :1145-1420 and :1795-1845; verify-tests-ran.sh in full; cases.jsonl:530-538; and docs/agents.md:322-546. I re-read every cited line before reporting.
ASSUMPTIONS: GNU bash semantics for `-c` and `>&`. Python `shlex.split` in posix mode is the tokenizer in `words_of`. The working tree is the state under review. The repair-07 diff is the proposed change and is not yet ratified.
RISKS: The remaining limits are documented and accepted under X-cl-A and known limit 1: a shell started by find -exec, ssh or parallel; a shell after a wrapper option with a separate value; other shells; and interpreters. Known limit 6 stands for the deletion of a top-level checked directory. The hooks are live before ratification (X-b7). Any `bash -lc` or `sh -c` habit is now blocked for every actor, the orchestrator included.
MANUAL ACTION REQUIRED: The human ratifies the repair-07 constitutional diff and restarts the session. The out-of-scope CLAUDE.md changes (X-06-1, X-06-2) still need the human's own review at ratification.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human ratification of repair-07 (with repair-05d and repair-06), session restart, then the Phase 1 human gate (human-gate.md and commit.txt).
