**Verdict: REQUEST_CHANGES.** One BLOCKER and four MAJOR findings survived verification. The documents, agent files, commands and MCP configuration largely conform to the spec and are consistent with each other. The defects are in `guard-dangerous.sh`, plus a gap in the settings deny list. I traced every finding line by line through the script with the exact input shown. I ran nothing: I have no shell tool.

Severity uses the work order's scale. BLOCKER here means the same as CRITICAL in my role file.

## Findings (most severe first)

**1. BLOCKER: Claude Code's own credential file can be read with no prompt and no block**
- **Where:** `.claude/hooks/guard-dangerous.sh:175-178` and `:194` (the secret-name rules), `:781-787` (the Read/Grep/Glob check); `.claude/settings.json:7` (`"Read"` is allowed without restriction) and `:59-60` (the `credentials` deny rules).
- **Input:** any agent, including code-reviewer, calls Read on `/home/majorandres/.claude/.credentials.json`. The file exists on this machine. I confirmed that with Glob and did not open it.
- **Trace:** the file name is `.credentials.json`. It is not in the secret-name list and does not start with `credentials.`. Nothing else in the secret check matches, so the guard exits 0. The deny rules `Read(//**/credentials)` and `Read(//**/credentials.*)` do not match a name that starts with a dot. Because `"Read"` is allowed outright, no prompt appears. Grep with `path=/home/majorandres/.claude` behaves the same way.
- **Impact:** the Claude account's OAuth tokens enter agent context and transcripts. Text injected through retrieved content could trigger the read. No other layer stops it. I did not verify whether Claude Code has its own built-in protection for this file.
- **Violates:** spec "Required hook and permission behavior" (block reads of generated credential files); decision E ("any generated credential files"); `CLAUDE.md:143-144`.
- **Owner:** factory-engineer.

**2. MAJOR: documentation-engineer's exclusions are not applied when the write target is a directory**
- **Where:** `guard-dangerous.sh:112-114` and `:267-269` (the fence is tested only against the literal target path); `:714-715` (mv and rm targets); `:729-733` (cp destination).
- **Inputs:** agent_type documentation-engineer, Bash. None of these uses any obfuscation:
  - `cp /tmp/agents.md docs/`: the only target is `docs`. It matches `docs/**`, and no exclusion matches `docs` itself, so the guard allows it. Bash then overwrites the constitutional file `docs/agents.md`.
  - `rm -rf docs`: the recursive-delete check (G1) catches only `/`, home, and top-level absolute directories, not relative `docs`. The fence check passes. This deletes `docs/agents.md`, `docs/agent-runs/**` (human evidence, possibly uncommitted mid-phase) and `docs/incidents/**`.
  - `rm -rf reports` or `cp -r /tmp/deployments reports/`: deletes or overwrites deploy-engineer's `reports/deployments/**`.
- **Impact:** the decision G claim at `docs/agents.md:325-327` is false. The data-destruction escalation rule is bypassed.
- **Owner:** factory-engineer.

**3. MAJOR: the shell-write parser misses redirect and target forms, so any Bash-holding agent, or the main thread, can overwrite the guard itself**
- **Where:** `guard-dangerous.sh:699-707` (`if t.endswith("&"): continue` skips every `>&FILE` redirect); `:730-733` (only a separate `-t DIR` is recognised, not `--target-directory=DIR` or `-tDIR`); `:742-745` (curl and wget only when the file name is a separate argument).
- **Inputs:**
  - `echo >& .claude/hooks/guard-dangerous.sh`: no write target is collected and every class passes, so the guard exits 0. Bash truncates the guard. From then on it is an empty executable that exits 0, which allows every tool call. `onFailure: block` does not help, because the hook does not fail.
  - test-engineer: `cp --target-directory=.claude/hooks tests/guard-dangerous.sh`. Only the source file is checked, and it is inside tests/, so the copy is allowed and replaces the guard.
  - `date >& .claude/.last-test-ru?` fakes the test marker. The marker check (M1) looks for the literal file name, and the glob avoids it. The same trick with `.claude/settings.local.jso?` lets an agent write `disableAllHooks` or broad allow rules into the local settings.
  - `curl -oCLAUDE.md <url>` and `wget -O.mcp.json <url>` overwrite constitutional files.
- **Why it is a defect, not an accepted limit:** the header at `:25-27` says the guard recognises redirections, cp, mv, curl -o and wget -O, and these forms of those commands are missed. The accepted limit (b), scripts an agent writes and then runs, is a separate and equally powerful path. That is why this is MAJOR rather than BLOCKER. Default permission mode still prompts the human for each of these commands.
- **Owner:** factory-engineer.

**4. MAJOR: the terraform apply/destroy and force-push protections (floor invariants 5 and 7, guard classes T1 and P1), and the AWS-destructive and profile checks (A1/S1/F1), are beaten by indirection in argument position and by inline git aliases**
- **Where:** `guard-dangerous.sh:464-468` (T1 matches literal words only); `:484-499` (P1 takes the first non-option word after `git` as the subcommand); `:565-580` (literal AWS service and operation); `:546` (the AWS_PROFILE-removal check, F1).
- **Inputs:**
  - `git -c alias.x=push x --force origin master`: the subcommand is read as `x`, so the guard passes. The deny rule `Bash(git push*)` does not match. The result is a real force push with the human's git credentials.
  - `p=push; git $p --force origin master`: passes the same way.
  - `t=destroy a=-auto-approve; terraform $t $a`: the terraform segment contains neither literal `destroy` nor `-auto-approve`, so it passes.
  - `v=rb; aws s3 $v s3://bucket --force`: the operation is read as `$v`, so no class matches.
  - `export -n AWS_PROFILE` and `env --unset=AWS_PROFILE aws …` are not covered by `:546`. The impact depends on a `[default]` AWS profile existing, which I did not verify.
- **Context:** class X1 (`:413-415`) already blocks a variable in command position, so indirection was in scope. The Group 3 report claimed invariant 5 was "held".
- **Backstops:** read-only IAM limits AWS and Terraform. Only the human's prompt stands in front of git push.
- **Owner:** factory-engineer.

**5. MAJOR: Bash secret-read (K1) and secret-print (K2) checks are easy to bypass**
- **Where:** `guard-dangerous.sh:180-215` (the secret check handles literal names, plus only leading or trailing `*`); `:638-648` (the K1 token loop); `:352-355` (K2 matches only `$NAME` and `${NAME}`); `:386-390` (`declare` is allowed whenever a name is given); `:785` (Read/Grep/Glob check the raw path, without resolving symlinks).
- **Inputs:**
  - `cat ~/.a?s/cred?ntials`: the guard passes, and the shell expands it to `~/.aws/credentials`, putting the admin `scholarchain` keys in the transcript. This breaks decision F.
  - `cat .e*` and `head .en[v]`: read `.env`.
  - `declare -p GITHUB_PERSONAL_ACCESS_TOKEN`: allowed, and it prints the token's value. The Group 3 manual actions have the human export this token in the shell, so the Bash tool inherits it.
  - `v=GITHUB_PERSONAL_ACCESS_TOKEN; echo ${!v}`: the regex only sees `v`, so this passes.
  - A symlink inside the repository pointing at a credential file passes the Read check. I did not verify whether the permission layer resolves symlinks.
- **Impact:** the claim at `docs/agents.md:342-348` ("any expansion … in any quoting form") is not supported. Decision E requires Bash reads of these paths to be blocked. This is MAJOR rather than BLOCKER because `cat` and `declare` are not allowlisted, so the human is prompted.
- **Owner:** factory-engineer.

**6. MINOR: the test-stop hook lets a subagent stop after it changed source through Bash**
- **Where:** `.claude/hooks/verify-tests-ran.sh:100-103` and `:115-118`.
- **Input:** hadoop-engineer runs `sbt hadoop/scalafmt`, which its role allows (`hadoop-engineer.md:29`) and which rewrites `modules/hadoop/**`. A shell redirect inside its own fence does the same. The transcript shows no Write or Edit call, so the hook exits 0 and the subagent stops with a stale marker.
- **Impact:** the main thread's repository-wide Stop check catches it later. `CLAUDE.md:74-75` and `docs/agents.md:323` describe the refusal as unconditional. The spec says to prevent a "source-changing agent" from stopping.
- **Owner:** factory-engineer.

**7. MINOR: `factory-engineer.md` has no ordered procedure section**
- The spec's "Required factory artifacts" asks for an ordered procedure in every agent file. `factory-engineer.md` has none, and refusal is covered only by its "Scope boundary" section.
- The Group 2 self-amendment was limited to the model pin and SubagentStop (`human-gate.md:32`). No record accepts this gap.
- **Owner:** factory-engineer, through a ratified amendment.

**8. NIT: the MCP approval claim is inaccurate**
- `docs/agents.md:362-363` says each server needs approval "at first use in a session". `.claude/settings.local.json:2-7` lists all four servers in `enabledMcpjsonServers`, so the approval persists across sessions.
- No agent gains privilege from this; decision 3 still holds.
- **Owner:** factory-engineer, for the wording only. `settings.local.json` itself is human-local.

**Findings by owner:** factory-engineer: 1 to 8. human: none.

## Checked and found sound
- **Agents:** 18 files, with names unique and equal to the file names. Every file has an explicit tools list. Model pins match the matrix, including the ratified Sonnet pin for deploy-engineer. code-reviewer has Read, Grep and Glob only. No file lists Agent, Task, an `mcp__` tool, `mcpServers`, `hooks` or `permissionMode`.
- **Ownership:** the guard's fence table equals the path ownership map for all 18 agents. dependency-updater's fence is empty, as R2 requires. Unknown agent types cannot write. The main thread can write only under `docs/agent-runs/phase-*/`.
- **Write, Edit and NotebookEdit checks:** paths are resolved with `realpath`, so `..` and symlinks are handled. Constitutional files are writable only when `agent_id` is present and `agent_type` is factory-engineer.
- **Fail-closed behaviour:** a missing python3, invalid JSON input, or an internal exception all exit 2.
- **Probe 3:** `echo 'terraform destroy'` is blocked by T1 (traced).
- **Direct forms of the protected classes are blocked:** force push, `--profile scholarchain`, `AWS_PROFILE=scholarchain`, `aws configure`, the K2 bare forms, `/proc/*/environ`, and the terraform MCP execution tools (blocked in both the deny list and the guard).
- **Test-stop hook:** the `stop_hook_active` loop guard runs first. It allows the stop when no source exists yet, and its refusal message names `sbt check`.
- **Other hooks:** `format-scala.sh` always exits 0. The validator's hook-mode exit codes are correct.
- **Commands:** all 5 set `disable-model-invocation: true`, none declares a forbidden key, and routing matches the lifecycle table and decision 2.
- **`.mcp.json`:** no secret values, only the `${GITHUB_PERSONAL_ACCESS_TOKEN}` placeholder. The read-only settings match the MCP table in `docs/agents.md`.
- **Other files:** `CLAUDE.md`, `docs/agents.md` and `docs/agent-runs/README.md` contain everything the Phase 1 work order requires, including the full human-gate template. `settings.local.json` is ignored by the global `~/.config/git/ignore`, so it is not committed.

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: phase-01 final review (read-only adversarial review of the complete Phase 1 agent system)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: reported, not observed. The repair-02 record reports 288/288 hook tests, 26/26 validator checks and 81/81 single-owner paths. Repair-04 reports the validator as OK (18 agents, 5 commands) and a 73/73 MCP audit. The hook test inputs are not in the repository, and none of the inputs in findings 1 to 5 appear in the archived test descriptions.
VALIDATION RESULTS: static trace only. Each finding was re-read against the cited lines.
ASSUMPTIONS: Bash semantics are GNU bash's: `>&word` writes to a file, redirect words are glob-expanded, and `git -c alias.*` works. `GITHUB_PERSONAL_ACCESS_TOKEN` is exported in the shell that starts Claude Code, as the Group 3 manual action instructs.
RISKS: Not verified: whether Claude Code protects `~/.claude/.credentials.json` itself; whether Read deny rules resolve symlinks or filter Grep results; whether the Grep tool searches hidden files (Grep with only `path` set could surface `.env` content); whether a `[default]` AWS profile exists.
MANUAL ACTION REQUIRED: The human decides whether to route findings 1 to 8 to factory-engineer as a repair round, then ratifies the repair and restarts the session.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: factory-engineer repair of findings 1 to 5, human ratification and session restart, then a re-review and the Phase 1 probes.
