# Phase 01 — repair-05 work order (code-review findings)

Use the factory-engineer agent to repair findings 1–8 in docs/agent-runs/phase-01/review-report.md. Read that report in full first.

## Ground rules
- Reproduce before fixing. For findings 1–6, first add the reviewer's exact inputs as regression cases and show what the current scripts do with them. Then fix, and show the result again. If an input is NOT actually let through today, say so and do not "fix" a non-defect.
- Tests only pipe hook-input JSON into the hook scripts. Never execute any of the bypass commands themselves.
- Make the hook tests reproducible: add .claude/hooks/tests/ (a cases file plus a runner script). Each case records the input JSON, the expected exit code, and the finding or guard class it covers. Recover the existing 288 cases if possible; otherwise rebuild coverage for every guard class.
- Include allowed-case checks so normal work still passes, for example: sbt check, sbt hadoop/scalafmt, git status, git diff, ls modules/*/src, cat build.sbt, terraform plan, aws s3 ls --profile scholarchain-ro.
- Prefer structural, fail-closed rules over listing more bypass spellings. The guard is a lexical filter and defense in depth. The real backstops are default-mode permission prompts, no allowlisted write commands, and read-only IAM. Document it that way.

## Required fixes

### 1 (BLOCKER) Credential files
a. Read, Grep and Glob: resolve the path with realpath, then allow it only inside these roots:
   - the repository root
   - /mnt/c/Users/junio/Desktop/cs441_project/ScholarChain
   - /mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial

   Block everything else. Grep and Glob with no path use the working directory. If any agent role needs another read root, list it under ESCALATIONS instead of adding it.
b. Secret-name rules for all tools and Bash, case-insensitive and including dot-prefixed names: *credential*, .netrc, .git-credentials, .pgpass, ~/.config/gh/**, ~/.docker/config.json, ~/.claude/.credentials.json, plus the existing decision E list.
c. settings.json deny: add the matching Read rules, including Read(~/.claude/.credentials.json), Read(//**/.credentials*), Read(~/.config/gh/**), Read(~/.git-credentials), Read(~/.netrc) and Read(~/.docker/config.json).

### 2 (MAJOR) Directory targets
- A write, copy, move or delete target T is allowed only if both of these hold:
  - T is inside the agent's fence.
  - No path owned by anyone else lies at or below T. That includes other agents, the human (docs/agent-runs/**) and constitutional files.
- Apply this to every agent, not only documentation-engineer.
- A recursive rm of a relative directory that contains another owner's paths is blocked.

### 3 (MAJOR) Write-target parsing
- Collect targets from every redirect form: >, >>, >|, &>, &>>, >&WORD (where WORD is not a digit or -), and N>FILE.
- cp, mv, install and ln: handle -t DIR, -tDIR and --target-directory=DIR, as well as the last-argument destination.
- curl: handle -o, -O, --output and the attached forms (-oFILE, --output=FILE).
- wget: handle -O, -OFILE and --output-document=FILE.
- Confirm that tee, dd of=, sed -i, truncate and touch are covered.
- Block any write target that contains a glob metacharacter (* ? [ ]), a $ expansion or a backtick.

### 4 (MAJOR) Indirection in git, terraform and aws
- Block any git, terraform or aws segment that contains $, a backtick, or eval or xargs feeding the command.
- git:
  - Block -c and --config-env.
  - Block git config writes of alias.*.
  - The subcommand must be a literal word.
- Block every form of removing or overriding AWS_PROFILE: unset, export -n, env -u, env --unset and env -i.

### 5 (MAJOR) Secret reads and prints
- For any Bash argument that contains a glob metacharacter or ~:
  1. Expand ~.
  2. Match the pattern against every protected path and name. Use bash semantics, so a leading dot must be matched explicitly.
  3. Expand the pattern with glob.

  Block on any hit.
- Block declare -p, declare -x, typeset -p, export -p, bare set, bare env, bare printenv, compgen -v, and ${!...} indirect expansion.
- Read, Grep and Glob use realpath (covered by 1a).

### 6 (MINOR) verify-tests-ran.sh
- Refuse the stop if any source or build file is newer than .claude/.last-test-run, or shows as changed in git status, no matter which tool changed it. Source and build files are modules/**, build.sbt and project/**.
- Keep the stop_hook_active guard and the allowance for when no source exists yet.

### 7 (MINOR) factory-engineer.md
Add an ordered Procedure section. This is a self-amendment: label it and show its diff separately.

### 8 (NIT) MCP approval wording
In docs/agents.md, state that MCP server approval is stored in .claude/settings.local.json and persists across sessions.

### Documentation accuracy
Correct the overclaims so they describe what the guard actually does and its known limits:
- the guard-dangerous.sh header (lines 25-27)
- docs/agents.md (lines 325-327 and 342-348)
- CLAUDE.md (lines 74-75)

## Out of scope
- Scripts an agent writes and then runs (accepted limit b).
- Interpreters such as python -c.
- Full shell-grammar parsing. Do not attempt it.

## Validation
- bash -n and shellcheck on all hooks.
- Parse every JSON file.
- Run validate-agent-files.sh and confirm 18 agents.
- Run the full hook test suite with counts per class.
- List every case that was allowed before this repair and is now blocked (new false positives).

## Report
- Use the standard report contract.
- Include the full diff.
- Include a regression table with the columns: finding, input, before, after.
- Save the report as docs/agent-runs/phase-01/agent-report-repair-05.md.
- Stop for human ratification.
