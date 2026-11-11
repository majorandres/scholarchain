## Phase-01 closure review (decision X-c7): findings 1 to 8 and documentation accuracy

**Overall verdict: REQUEST_CHANGES.**

All eight findings are closed. Every input the reviewer reported is now blocked. I traced each one statically through the current working tree, which includes the uncommitted repair-06 changes.

The documentation-accuracy check found one MAJOR overclaim (finding A below) and one MINOR omission (finding B). A is why the verdict is REQUEST_CHANGES. Under X-c6 and X-c7, a wording correction by factory-engineer is enough to close A.

I ran nothing (I have no shell). Test counts are as the orchestrator reported them.

### Verdicts on findings 1 to 8

| # | Verdict | Trace of the reviewer's inputs through the current files |
|---|---|---|
| 1 | CLOSED | **Read `~/.claude/.credentials.json`:** `.credentials.json` is in `SECRET_NAMES` (guard-dangerous.sh:299-300). `is_secret` matches it (:363), and `check_read` blocks it as K1 (:517-521). **Grep with path `~/.claude`:** the path resolves outside every read root, so K3 blocks it (:558-559). The pattern at :488-490 only admits `.../<session>/tool-results`. **Second layer:** settings.json:63-65 adds `Read(//**/.credentials*)` and `Read(~/.claude/.credentials.json)`. Cases F1-01 and F1-02 cover both. |
| 2 | CLOSED | **documentation-engineer `cp /tmp/agents.md docs/`:** the target `docs/` is inside the fence, so `allow()` runs `check_subtree` (:566-568, :625). The trailing slash makes the target count as a directory (:252). The constitutional glob `docs/agents.md` lies below `docs`, so W1 blocks it (:257-269). **`rm -rf docs`:** blocked the same way, since `isdir` is true. **`rm -rf reports` and `cp -r /tmp/deployments reports/`:** deploy-engineer's `reports/deployments/**` lies below the target, so both are blocked. The X-c2 exemption for mkdir and rmdir does not touch any of these inputs. |
| 3 | CLOSED-AS-NARROWED-BY-DECISION (X-c1, E-c2-6) | **`echo >& .claude/hooks/guard-dangerous.sh`:** the `>&` target is now collected (:1022-1024), and C1 blocks it (:590-596). **`cp --target-directory=.claude/hooks …`:** the target directory is parsed (:790-792), and C1 blocks it. **`date >& .claude/.last-test-ru?` and `… >& .claude/settings.local.jso?`:** W4 blocks the glob character in the target (:1724). **`curl -oCLAUDE.md`:** parsed at :852-858, then C1. **`wget -O.mcp.json`:** parsed at :911-920, then C1. **Residual forms in the same class**, accepted by X-c1 and E-c2-6 and listed as known limits 2 and 3: single-operand `ln -s`, `install -d`, and the extra curl and wget output options. See also finding A. |
| 4 | CLOSED-AS-NARROWED-BY-DECISION (E3, X-d1, X-d2) | **`git -c alias.x=push x --force …`:** P1 git-config-injection blocks it (:1239-1244). **`p=push; git $p …`:** the subcommand contains `$`, so it is blocked (:1196-1200). It would also fail the `GIT_ALLOWED` list. **`t=destroy …; terraform $t $a`:** T1 indirection (:1201-1208). **`v=rb; aws s3 $v …`:** A1 indirection (:1209-1214). **`export -n AWS_PROFILE` and `env --unset=AWS_PROFILE aws …`:** `check_profile_removal` blocks both (:1276-1280, :1299-1305). **What E3 narrowed:** `$` is blocked only in command-word positions. **Accepted residuals:** X-d1 (git configuration injected through environment variables, known limit 5) and X-d2 (write forms of branch, remote and config). |
| 5 | CLOSED-AS-NARROWED-BY-DECISION (E-c2-2, E-c2-3, X-b13, X-d8) | **`cat ~/.a?s/cred?ntials`:** step 2 matches the segment `.a?s` against `.aws` (:430-432). **`cat .e*` and `head .en[v]`:** both match the dot-name `.env` (:433-436). **`declare -p GITHUB_PERSONAL_ACCESS_TOKEN`:** K2 blocks it (:755-756). **`echo ${!v}`:** K2 blocks it (:710-712). **Symlink through Read:** `resolve_read` uses `realpath` with strict mode, and `is_secret` runs on the resolved path (:549-557). **Accepted residuals:** non-dot names match only when the file exists (E-c2-2, X-b13), `declare -x NAME` is allowed (E-c2-3), and a Bash argument that is an innocuously named symlink is not resolved (X-d8, known limit 7). See also finding A. |
| 6 | CLOSED-AS-NARROWED-BY-DECISION (E4, X2) | hadoop-engineer's agent file lists Bash, so it is not treated as read-only (verify-tests-ran.sh:156-158). After `sbt hadoop/scalafmt` rewrites `modules/hadoop/**`, those files are newer than both the subagent's start time and the marker, so the stop is refused (:166-177). This no longer depends on which tool made the change. E4 replaced the "git status" requirement with the timestamp check. X2 exempts read-only agents and limits the check to changes after the subagent started. See finding B for the documentation of the remaining limits. |
| 7 | CLOSED | factory-engineer.md:106-120 now has an ordered, numbered Procedure section with 11 steps. The file is unchanged in the working tree, so the version committed at HEAD is in force. |
| 8 | CLOSED | docs/agents.md:526-529 now states that MCP approval is stored in `.claude/settings.local.json` under `enabledMcpjsonServers` and persists across sessions. |

### Documentation-accuracy result

Most of the text matches the code. I checked these and found them accurate:
- the guard header at :16-42 and :52-65, apart from the claims in A;
- docs/agents.md:401-460, apart from :453-454, plus known limits 2 to 5 and 7;
- the repair-06 fence text: docs/agents.md:364-369, the R2 text and :414-415, against `FENCES`, `SHARED`, `foreign_rows` and the Edit-only rule at guard-dangerous.sh:157, :165, :241-244 and :618-624;
- CLAUDE.md:109-112 and :187-191;
- verify-tests-ran.sh:20-33.

Two items do not hold.

**A. MAJOR: the docs say literal `sh -c` / `bash -c` text is analysed, but write-target, eval and K2 command-word checks never look inside it**

- **Overclaiming text:**
  - guard-dangerous.sh:44-46 and :48-49: all command text, including quoted text, is treated as commands, and doing otherwise "would reopen `bash -c '...'`".
  - guard-dangerous.sh:42, plus the comment at :1141: "eval is blocked everywhere".
  - docs/agents.md:466-468, known limit 1: only "`sh -c` text built at run time" is unseen.
  - docs/agents.md:453-454: "eval is blocked everywhere (X1)".
  - docs/agents.md:350-362: the K2 list, which names known limit 1 as its only exception.
  - docs/agents.md:332-334 and :339: the decision G constitutional-write claim; its limits pointer leads back to known limit 1.
- **What the code does:**
  - The write-target lexer keeps quotes. The `-c` string comes out as a single word (:984-1001). The command word is `bash`, which is not a write command (:1661-1712), so no write target is collected.
  - X1 checks eval only when eval is the command word (:1319-1327).
  - K2's command-word checks look only at the first word after wrappers, here `bash` (:717-722).
  - Only the phrase checks see inside the string: T1, P1/P2, F1, the git subcommand list, the `$NAME` secret-variable rule, and M1.
- **Inputs that pass the guard today (static trace; I ran none of them):**
  - main thread: `bash -c 'echo x > CLAUDE.md'`
  - main thread: `sh -c 'echo >& .claude/hooks/guard-dangerous.sh'`
  - `bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'`
  - `bash -c 'eval x'`
- **Scope:** I am not reopening findings 3 or 5. Their reported inputs are blocked. The repair-05 work order lists interpreters as out of scope, so the gap itself may already be an accepted limit. The defect is that the docs state the opposite.
- **Impact:** the human ratifying the guard would believe that literal shell `-c` writes to the guard and constitutional files, and K2 prints, are blocked. The only remaining backstop is the default-mode permission prompt.
- **Owner:** factory-engineer. Under X-c6 and X-c7, either correcting the wording in the five places above or adding a code rule closes it.
- **Related nit:** docs/agents.md:495-496 lists `eval` among guarded phrases that are falsely blocked inside quoted text. `echo 'eval x'` is not blocked; only an eval in command position is.

**B. MINOR: known limit 6 leaves out deleting or renaming a whole top-level checked directory**

- **Where:** verify-tests-ran.sh:35-37 and :73-81; docs/agents.md:330 ("deletions and renames") and :484-488.
- **What the code does:** `walk_checked` skips a missing top-level checked directory, and it never checks the project root's mtime.
- **Input:** rag-engineer runs `rm -rf prompts`, which its fence allows, while other checked files still exist. The SubagentStop finds no changed entry and lets the agent stop. The repository-wide check would miss it too.
- **What the docs say:** the limit lists only root-level `build.sbt` and `.scalafmt.conf`, and the deletion of every checked file.
- **Owner:** factory-engineer, wording only.

**Observation, not a finding.** CLAUDE.md:33 lets `integrationTests` depend on every other module, but CLAUDE.md:82-85 rules out the `sparkAnalytics` edge. This is the open question 1 that repair-06 escalated to the human, so it is already flagged.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| A | MAJOR | guard-dangerous.sh:42, :44-49, :1141; docs/agents.md:332-339, :350-362, :453-454, :466-468 | main thread `bash -c 'echo x > CLAUDE.md'`; `bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'`; `bash -c 'eval x'` | The docs claim coverage of literal shell `-c` text that the write-target, eval and K2 command-word checks do not provide. Ratification would rest on a false description of the guard's self-protection. | factory-engineer | Static trace of `check_command`: lex_line :984-1001, write loop :1661-1712, X1 :1319-1327, K2 :717-722. No other branch blocks these inputs. |
| B | MINOR | verify-tests-ran.sh:35-37, :73-81; docs/agents.md:330, :484-488 | rag-engineer `rm -rf prompts`, then SubagentStop | The stop is allowed, and the documented limits do not mention this case. | factory-engineer | Traced `walk_checked` and the SubagentStop branch at :155-177. |

FINDINGS BY OWNER
factory-engineer: A, B

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: docs/agent-runs/phase-01/closure-review-prompt.md (decision X-c7). This is the closure review of findings 1 to 8 in review-report.md after repair-05a to 05d, extended by the orchestrator to cover repair-06 in the documentation-accuracy check.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. On the current working tree, `.claude/hooks/validate-agent-files.sh` printed "OK (18 agents, 5 commands, matrix rows 18, hook test cases 510)" and exited 0. `.claude/hooks/tests/run-hook-tests.py` printed "TOTAL 510 PASS 510 FAIL 0 OPEN 0 STALE 0". I confirmed by Grep that cases.jsonl holds the reviewer inputs for findings 1 to 3. I did not grep-confirm the cases for findings 4 to 6. The only `bash -c` case in cases.jsonl is G-004 (terraform destroy). No case covers a write, eval or K2 command inside a literal `sh -c` string.
VALIDATION RESULTS: Static trace only. I re-read every cited line for findings 1 to 8 and for A and B, and kept only the claims that held.
ASSUMPTIONS: GNU bash semantics: a `-c` string runs as a script, and `>&word` writes a file. The hook input carries an absolute `cwd`. The guard's `home` is `/home/majorandres`. The commit at HEAD (df1f259) is the ratified state, and repair-06 is proposed and not yet ratified.
RISKS: I did not verify whether Claude Code's permission layer or its built-in protections stop the inputs in A. Default-mode prompts are expected to, because `bash` is not allowlisted. Findings 4 and 5 keep their decision-accepted residuals (X-d1, X-d2, X-d8, E-c2-2, E-c2-3).
MANUAL ACTION REQUIRED: The human decides on routing A and B to factory-engineer once (X-c7), as a wording correction or a code rule, then ratifies and restarts the session. The human also still has to decide repair-06 open question 1 (`integrationTests` and `sparkAnalytics`).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: factory-engineer correction of A and B (one pass, X-c7), human ratification of repair-05d and repair-06 with a session restart, then the Phase 1 human gate.
