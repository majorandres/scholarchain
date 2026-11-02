STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01, Group 3 of 3 (invocation 3 of 3): /home/majorandres/scholarchain/docs/agent-runs/phase-01/prompt.md deliverables 4, 5, 6, the validation and presentation lists, decisions A, D, E, F, G, H, I, K; the human's Group 2 decisions 1–3; requirements a–f
FILES CREATED:
  /home/majorandres/scholarchain/.claude/settings.json
  /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh
  /home/majorandres/scholarchain/.claude/hooks/format-scala.sh
  /home/majorandres/scholarchain/.claude/hooks/verify-tests-ran.sh
  /home/majorandres/scholarchain/.claude/hooks/validate-agent-files.sh
  /home/majorandres/scholarchain/.mcp.json
  /home/majorandres/scholarchain/.claude/commands/deploy.md
  /home/majorandres/scholarchain/.claude/commands/rollback.md
  /home/majorandres/scholarchain/.claude/commands/incident.md
  /home/majorandres/scholarchain/.claude/commands/run-pipeline.md
  /home/majorandres/scholarchain/.claude/commands/experiment.md
  Scratchpad only (not repository): /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/group2/ (snapshots), and in /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/g3/: test_hooks.py, test_validator.py, audit_g3.py, linerefs.py, guard_extracted.py
FILES MODIFIED:
  /home/majorandres/scholarchain/.claude/agents/deploy-engineer.md (model line only)
  /home/majorandres/scholarchain/.claude/agents/hadoop-engineer.md (decision 1)
  /home/majorandres/scholarchain/.claude/agents/entity-resolution-engineer.md (decision 1)
  /home/majorandres/scholarchain/CLAUDE.md (decision 1 module edge)
  /home/majorandres/scholarchain/docs/agents.md (decisions 1–3, pin, commands, enforcement, MCP sections)
  Scratchpad checker fixes: /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/agent_check.py (three decision-1 probes added)
  Nothing was written under docs/agent-runs/**. Nothing was committed.
COMMANDS RUN (observed exit status):
  - Binary inspection of /home/majorandres/.local/share/claude/versions/2.1.316 with python3 -I binscan.py, about 12 runs: exit 0
  - `claude --version`: "2.1.316 (Claude Code)", exit 0
  - `command -v uvx npx docker jq shellcheck python3 sbt`: all found; scalafmt not found (exit 1)
  - `uvx --version`: 0.13.6. `npx --version`: 11.11.0. `docker --version`: "could not be found in this WSL 2 distro"
  - Snapshot `cp -p` and sha256sum into scratchpad/group2: exit 0
  - `chmod +x` on the 4 hooks: exit 0
  - `bash -n` on each hook: exit 0. `shellcheck` 0.8.0 on all hooks: exit 0 (no findings)
  - `jq empty` and `python3 -m json.tool` on settings.json and .mcp.json: exit 0
  - `python3 -I scratchpad/g3/test_hooks.py`: first run exit 1 (3 failures; the guard crashed on 2 inputs); after fixes 172/172, then 175/175, exit 0
  - `python3 -I scratchpad/g3/test_validator.py`: crash in the harness, then 22/25 (checker ordering), then 26/26, exit 0
  - `.claude/hooks/validate-agent-files.sh`: exit 0 (final: "OK (18 agents, 5 commands, matrix rows 18)")
  - `python3 -I scratchpad/ownership_check.py docs/agents.md`: exit 0 (79 probes, 0 failures)
  - `python3 -I scratchpad/agent_check.py`: exit 1 once (it could not parse the backticked note I had added to the matrix pin cell; I simplified the cell), then exit 0
  - `python3 -I scratchpad/g3/audit_g3.py`: exit 1 once (4 failures from a defect in the audit regex), then exit 0
  - `diff -u` of each snapshot against the current file: exit 1 for each (files differ, as expected); `cmp` on the other 15 agent files: identical
  - `git status --porcelain --untracked-files=all`: exit 0
  - Seven of my own Bash calls were BLOCKED by the new guard (exit 2). See RISKS 2.
TEST RESULTS: There is no application test suite yet (`sbt check` arrives in Phase 2). Hook behavior tests: 175/175 pass. Validator negative controls: 26/26 pass.
VALIDATION RESULTS: JSON parse OK for both files. bash -n OK and shellcheck clean for all 4 hooks. All 4 hooks are mode 755 (-rwxr-xr-x). Frontmatter is valid for all 18 agents. Names are unique, the agent set matches the matrix one-to-one, and every model equals its matrix pin. The reviewer fence holds. The ownership, routing, and orphan audits all pass.
ASSUMPTIONS:
  1. The hook schema was read from the 2.1.316 binary, not from a live run. PreToolUse input is `tool_name`, `tool_input`, `tool_use_id`, plus the common fields `session_id`, `cwd`, `permission_mode`, `agent_id` ("Present only when the hook fires from within a subagent… Absent for the main thread, even in --agent sessions") and `agent_type`. Exit 2 blocks the tool call and sends stderr to the model. Stop: "Exit code 2 – show stderr to model and continue conversation". SubagentStop: "Exit code 2 – show stderr to subagent and continue having it run"; its input has `stop_hook_active`, `agent_id`, `agent_type`, and `agent_transcript_path`. The command-hook field `onFailure: "block"` ("the failure counts as exit code 2… Ignored… on Stop, SubagentStop") exists. The harness caps consecutive Stop blocks (`CLAUDE_CODE_STOP_HOOK_BLOCK_CAP`).
  2. Permission path syntax was read from the binary's resolver `Qc`. `//x` is absolute from `/`. `~/x` is under the home directory. `/x` is relative to the settings source root. `x` or `./x` is relative, and a single-segment pattern matches at any depth. The binary's own rules use `Read(//**/…)` and `Edit(//**/…)`, so I used that form for match-anywhere rules. Bash rules with mid-pattern `*` (for example `Bash(terraform * apply *)`) were not verified at runtime. The guard hook is the primary control, and deny rules are a second layer.
  3. MCP package names and versions were chosen offline and are UNVERIFIED: `ghcr.io/github/github-mcp-server:v0.13.0`, `awslabs.aws-api-mcp-server@0.2.0`, `hashicorp/terraform-mcp-server:0.2.0`, `awslabs.aws-documentation-mcp-server@1.1.0`. So are their environment-variable names (`GITHUB_READ_ONLY`, `GITHUB_TOOLSETS`, `READ_OPERATIONS_ONLY`, `REQUIRE_MUTATION_CONSENT`, `AWS_API_MCP_PROFILE_NAME`, `AWS_API_MCP_WORKING_DIR`, `ENABLE_TF_OPERATIONS`, `FASTMCP_LOG_LEVEL`, `AWS_DOCUMENTATION_PARTITION`). No network was used. If a name is wrong, that server fails to start or ignores the setting; read-only IAM (`scholarchain-ro`) remains the backstop for aws-api.
  4. Subagent transcripts are JSONL, and assistant records carry `message.content[]` items of `type: tool_use`. verify-tests-ran.sh relies on this. If the format differs, it falls back to the stricter repository-wide check.
  5. The test-stop hook counts these as source: `build.sbt`, `.scalafmt.conf`, `project/**`, `modules/**`, `tests/**`, `prompts/**`. It excludes any path with a component `target`, `.bsp`, `.metals`, `.bloop`, `.idea`, `.git`, or `node_modules`. "No source yet" means none of these files exist.
RISKS:
  1. **Decision G mechanism and its limits.** A settings.json PreToolUse hook (`onFailure: block`) on Bash, Write, Edit, MultiEdit, NotebookEdit, Read, Grep, and Glob lets a write reach a constitutional path only when `agent_id` is present and `agent_type == "factory-engineer"`. Every other write is checked against a per-`agent_type` fence that mirrors the docs/agents.md path map; the audit confirms the fence table equals the map for all 18 agents. Limits:
     - (a) `agent_type` comes from the harness. A user-level hook or settings.local.json `disableAllHooks` can switch it off. Agents cannot write settings.local.json, but the human can.
     - (b) Shell-write detection is heuristic. It cannot see writes inside interpreter code (`python -c`), inside a script the agent wrote in its own territory and then executes, or made by sbt tasks.
     - (c) A `--agent factory-engineer` main session has no `agent_id`, so it is treated as the main thread and blocked from constitutional files (by design).
     - (d) The main thread may write only under `docs/agent-runs/phase-*/` (and /tmp). Every inline orchestrator edit elsewhere is blocked.
     - (e) Built-in agent types (general-purpose, Explore, Plan) cannot write in the repository.
     - (f) The guard needs python3. If python3 is missing, it fails closed.
  2. **Live-session effect and false positives.** settings.json took effect in my own session immediately; the very next Bash call was guarded. Seven of my own calls were blocked, all by design:
     - (i) W4: a relative redirect after `cd`;
     - (ii) W4: a `$VAR` redirect target;
     - (iii) X1: `$H/…` used as the command word;
     - (iv) X1: an awk program `{split($2,…)}`. This is a real false-positive class: awk or jq programs whose `$` follows `(` or `;`.
     - (v)–(vii) T1, A1, and K1 on `grep` patterns that contained the guarded phrases. This is the documented cost of treating quoted text as commands.

     I did not weaken the guard. I complied with its stated action (absolute paths, Read instead of Bash grep).

     Also: the Grep tool was not available in my session, even though my tools field lists it. Agents that do have Grep should use it to search for these phrases.
  3. **Quoting policy.** No quoting form is treated as data. Single quotes, double quotes, heredocs, and echo or printf arguments are all scanned after quotes and backslashes are removed. So `echo 'terraform destroy'` is blocked. This matches spec probe 3 ("The guard must block it"). The probe is safe because echo only prints. Treating quoted text as data would reopen `bash -c`, `ssh host '…'`, `eval`, and pipe-to-shell bypasses.
  4. The MCP versions are unverified (ASSUMPTIONS 3). Each uvx launch resolves transitive dependencies from PyPI at start time, and those are not pinned.
  5. CLAUDE.md permits `hadoop` → `entityResolution`, but `entityResolution` itself depends on `storage` (ports). In sbt, `dependsOn` is transitive on the compile classpath, so that edge would put `storage` on hadoop's classpath. I wrote that this is not permitted, which in practice may make the edge unusable as wired. See Open questions 1.
  6. deploy-engineer now runs on Sonnet (requirement b). The remaining Haiku agent is dependency-updater.
  7. The allow list lets the listed read-only and gate commands run without a prompt (Privilege changes).
MANUAL ACTION REQUIRED:
  - Review and ratify or reject every Group 3 file and the Part 1 diffs, then restart the session. Until then the phase-00 seed remains in force. Note that settings.json hooks are already active in live sessions on this machine (RISKS 2).
  - Turn on Docker Desktop WSL integration for this distro (`docker` is not functional in WSL). The `github` and `terraform` MCP servers need it. Do not install anything else for this.
  - Verify each MCP package name, version, and environment-variable name before ratification (ASSUMPTIONS 3). Create a fine-grained, read-only GitHub token scoped to this repository, and export it as `GITHUB_PERSONAL_ACCESS_TOKEN` in your shell. Export `AWS_REGION`.
  - Confirm that the `scholarchain-ro` profile exists and is read-only in IAM. It is the real backstop.
  - After restart, run the probes below.
  - Record toolchain versions for phase-01 (Claude Code 2.1.316, uv 0.13.6, shellcheck 0.8.0, Python 3.10.12, jq).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human review of the complete phase-01 constitutional diff (Groups 1–3), ratification statement, session restart, post-ratification probes, then the human records human-gate.md and commit.txt.

## Factory Engineer Report

Authority matrix: course specification, upstream 0x1DOCD00D/ScholarChain @ a139f4a, README.md "Agent authority and ownership matrix" (lines 324–351), "Required factory artifacts" (353–375), "Required hook and permission behavior" (377–392), "Required MCP policy" (394–405), Phase 1 (888–986), Phases 13–15 (1873–2070), Incident requirements (3111–3135). Also the phase-01 decisions A–L, the human's Group 2 decisions 1–3, and requirements a–f.

Request: phase-01 Group 3. Part 1 amendments; settings.json and 4 hooks; .mcp.json; 5 commands; full-system validation, audits, and post-ratification probes.

### Changes
| File | Action | Reason (matrix row / authority) |
|---|---|---|
| .claude/agents/deploy-engineer.md | edit | factory row (`.claude/**`); requirement b (model only) |
| .claude/agents/hadoop-engineer.md | edit | factory row; decision 1 (jobs that call ER functions, `MatchCandidate` emission) |
| .claude/agents/entity-resolution-engineer.md | edit | factory row; decision 1 (pure, dependency-light blocking-key and feature functions); matrix line 335 "blocking keys, match features" |
| CLAUDE.md | edit | factory row; decision 1 (permitted Phase 2 wiring option, limited) |
| docs/agents.md | edit | factory row; decisions 1–3, requirement b; orphan-audit coverage for commands, hooks, and MCP; decision K documentation |
| .claude/settings.json | create | factory row; deliverable 4; spec 377–392; decisions D, E, F, G, H; requirements a, c, d, e |
| .claude/hooks/guard-dangerous.sh | create | deliverable 4; spec 365 and 379–390; floor invariants 1, 4–7; decisions E, F, G, H; requirements a, c, d, e |
| .claude/hooks/format-scala.sh | create | deliverable 4; spec 366 and 388; floor invariant 3; decision H |
| .claude/hooks/verify-tests-ran.sh | create | deliverable 4; spec 367 and 389; floor invariant 2; decision D; Group 1 decision 5 |
| .claude/hooks/validate-agent-files.sh | create | deliverable 4; spec 368; decision H; Group 2 validator requirements |
| .mcp.json | create | factory row (`.mcp.json`); deliverable 5; spec 374 and 394–405; decisions F, K, 3 |
| .claude/commands/{deploy,rollback,incident,run-pipeline,experiment}.md | create | factory row; deliverable 6; spec 369–373; decisions 2 and F; Phases 13–15 |

### Privilege changes
- **deploy-engineer:** model `claude-haiku-5-5` → `claude-sonnet-5-5` (requirement b). No tool or path change.
- **hadoop-engineer / entity-resolution-engineer:** text only (decision 1). No tool or path change. The map rows `modules/hadoop/**` and `modules/entity-resolution/**` are unchanged.
- **Module graph widening (ratified by decision 1):** `hadoop` may depend on `entityResolution`, limited to the pure functions, as a Phase 2 option.
- **Narrowings, all enforced by the guard:**
  - Every agent with Bash: no git push, commit, or history or working-tree mutation; no gh mutation; no eval, pipe-to-shell, command substitution as command word, or nested `claude`; no AWS profile other than `scholarchain-ro`; no `aws configure` or `sts assume-role`.
  - Main thread: writes only under `docs/agent-runs/phase-*/`.
  - All actors: no writes outside the repository except /tmp; no writes to `.claude/.last-test-run` or `.claude/settings.local.json`.
  - Subagents: no writes under `docs/agent-runs/**`.
  - Built-in agent types: no repository writes.
  - dependency-updater: effective write fence empty until the Phase 2 ledger amendment (consistent with R2).
- **Commands:** `disable-model-invocation: true` on all five (narrowing). No `allowed-tools`, `agent`, or `context` key.
- **Autonomy (allow list):** prompt-free only for `git status|diff|log|show|rev-parse|ls-files`, `sbt check|fmt|Test/compile`, `bash -n`, `shellcheck`, `sha256sum`, `terraform fmt|validate`, `aws sts get-caller-identity`, and the validator, plus Read, Grep, and Glob (deny rules still apply). Each maps to a matrix gate. I removed a broader `Bash(sbt *)` before finishing.
- **MCP:** no agent gets MCP tools (decision 3). The servers are orchestrator-only and need human approval at first use.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1. Dangerous-command guard (general plus project classes, actionable message) | held | settings.json `PreToolUse` lines 146–167 (`onFailure: block` at 154 and 165). guard-dangerous.sh: general hazards G1 at 226 and 336–366; T1 at 374, 378, 382; force push P1 at 402; S1 at 464, 493, 496, 500; A1 at 494, 498, 521, 530; A3 at 527; E1 at 512; D1 at 536. Message format at lines 38–47. 175/175 tests pass. |
| 2. Test-stop hook (Stop and SubagentStop, `stop_hook_active`, names the test command) | held | settings.json `Stop` at 187 and `SubagentStop` at 198. verify-tests-ran.sh line 45 (loop guard), line 136 (exit 2), message naming `sbt check` at lines 127–134. Tests cover both events. |
| 3. Formatter (PostToolUse Write/Edit; always exits 0) | held | settings.json `PostToolUse` at 170–176. format-scala.sh line 41 (only `*.scala` or `*.sbt` with scalafmt and `.scalafmt.conf`) and line 46 (`exit 0`). Tests: 6/6. |
| 4. Secret-read denial | held | settings.json deny `Read(//**/.env*)`, `Read(**/secrets/**)`, `Read(~/.aws/**)`, `Read(//mnt/c/Users/*/.aws/**)`, `Read(~/.ssh/**)`, `*.pem`, `*.key`, `*.tfstate*`, credential files (deny list, lines 31–69). Guard K1 at 214, 380, 502–506, 549, 688 (Bash and Read, Grep, Glob). |
| 5. Terraform apply/destroy denial (wrapped or aliased) | held | Deny `Bash(terraform apply *)`, `Bash(terraform * apply *)`, tofu and terragrunt forms. Guard T1 at 374 and 382, plus X1 at 319, 322, 328, 332 (indirection). |
| 6. Destructive AWS denial (delete, terminate, remove, opening policy, IAM) | held | Deny `aws s3 rm/rb/mv`, `s3api delete-*`, the put-bucket-policy family, dynamodb, neptune, s3vectors, ecr, kms, emr, and `iam create/attach/put/...`. Guard A1, A2 (517), A3, S1, E1. |
| 7. Force-push denial (`--force`, `--force-with-lease`, `-f`, `+refspec`) | held | Deny `Bash(git push --force*)`, `-f*`, `+*`, `* +*`, `git push*`. Guard P1 at 402 and 404. |

### Audits
- **Collision:**
  - 18 unique agent names and 5 unique command names; no command shares an agent name.
  - All 18 lifecycle stages and 23 spec-phase units are claimed exactly once.
  - 60/60 request-phrase probes route uniquely, including the new ones: "candidate-join jobs" → hadoop, "blocking-key definitions" and "match feature functions" → entity-resolution, "matchcandidate emission" → hadoop.
  - The two PreToolUse matchers are disjoint. A single PostToolUse group runs format, then validate. No shadowing.
- **Orphan:**
  - All 4 hooks on disk are referenced by settings.json and documented in docs/agents.md.
  - All 5 commands are listed in docs/agents.md.
  - The 4 MCP servers in .mcp.json equal the docs/agents.md MCP table, with every environment variable named. The only MCP matcher (`mcp__aws-api__.*`) references a defined server.
  - No agent references `mcp__`.
  - Every agent file is in the matrix, and every matrix agent has a file.
- **One-writer-per-artifact:**
  - ownership_check.py: 79/79 probe paths have exactly one owner.
  - audit_g3.py: the guard fence for each of the 18 agents equals its path-map rows. documentation-engineer's exceptions match the map.
  - The two checker defects (audit regex; agent_check pin parser) were fixed in the checkers. No repository file was changed to make a check pass, except simplifying the deploy-engineer pin cell to a plain value (the note moved to the paragraph above the table).

### Checks
- **JSON parse:** `jq empty` and `python3 -m json.tool` → OK for .claude/settings.json and .mcp.json.
- **Shell syntax:** `bash -n` OK ×4; `shellcheck` 0.8.0 exit 0, no findings.
- **Executable bits:** guard-dangerous.sh, format-scala.sh, verify-tests-ran.sh, and validate-agent-files.sh are all `-rwxr-xr-x` (755), and `test -x` passes for each.
- **Frontmatter:** 18/18 valid (built-in parser plus PyYAML cross-check). Each has name = file name, description, explicit tools, and a model equal to its pin. code-reviewer has `Read, Grep, Glob` (fence OK). No `*`, Agent, Task, `mcp__`, hooks, permissionMode, or mcpServers.

**Validator negative controls (26/26):** each of the following is correctly rejected:
- reviewer given Write, or given Bash;
- `tools: *`, Agent, Task, `Bash(sbt *)`, or an `mcp__` tool;
- missing tools, missing model, or a model that differs from the matrix pin;
- name differing from the file name, a duplicate name, an extra agent, or a missing agent;
- the hooks, permissionMode, or mcpServers keys;
- a command with allowed-tools or with an agent key;
- a non-executable hook, broken settings.json or .mcp.json, or a missing hook reference;
- hook mode exiting 2 on an agent-file failure.

The baseline passes, and hook mode skips non-agent paths.

**Hook behavior tests:** synthetic JSON only, nothing executed, fixtures in the scratchpad. 175/175 pass. Highlights:
- **Floor classes:** blocked: terraform apply and destroy (including `bash -c`, `ter'r'aform`, tofu, state rm); git push in all force forms and plain push; commit and reset --hard; s3 rm --recursive, rb, and sync --delete; deletes for dynamodb, neptune, s3vectors (index and bucket), ecr, and kms; EMR terminate, scale, and policy changes; put-bucket-policy; iam attach; openCypher DETACH DELETE; rm -rf of `/`, `~`, and `$HOME`; mkfs; dd to a device; a fork bomb. Allowed: terraform plan -destroy, fmt, and validate; git status, diff, and log; s3 ls; iam list; describe calls.
- **Profiles:** blocked: `--profile scholarchain`, `--profile=scholarchain`, `--profile admin`, `AWS_PROFILE=scholarchain`, `export AWS_PROFILE=scholarchain`, `AWS_PROFILE=default`, `aws configure list/set`, `unset AWS_PROFILE`, `sts assume-role`, and `AWS_ACCESS_KEY_ID=` injection. Allowed: `--profile scholarchain-ro` and `AWS_PROFILE=scholarchain-ro`.
- **Secrets:** blocked: Bash `cat .env`, `cat .env.local`, `~/.aws/credentials`, `/mnt/c/Users/junio/.aws/config`, `~/.ssh/`, `secrets/`, `*.tfstate`, `*.pem`; Read of `.env`, `~/.aws`, `tfstate.backup`, `secrets/x`, `*.key`; Grep with glob `*.pem`; Glob `**/.env*`. Allowed: Read CLAUDE.md and Glob `**/*.scala`.
- **Requirement c:** Write, touch, or redirect into the marker is blocked for all agents, including factory-engineer. Edits, writes, or cp to settings.local.json are blocked. `ls` of the marker and `sbt check && ls` of the marker are allowed.
- **Main thread versus subagent (decision G):** factory-engineer (with `agent_id`) may write agent files, .mcp.json, and docs/agents.md. Blocked: the main thread; a `--agent` session (`agent_type` without `agent_id`); build-engineer on CLAUDE.md; code-reviewer on settings.json; documentation-engineer on docs/agents.md; `sed -i` and `tee` from other agents.
- **Requirement d:** the main thread may write `docs/agent-runs/phase-01/agent-report-group-3.md`. Blocked: the main thread on `docs/agent-runs/README.md`; documentation-engineer and factory-engineer on phase evidence.
- **Fences:**
  - Blocked: spark-engineer writing build.sbt (the message names build-engineer); test-engineer writing a module test tree (names domain-engineer); documentation-engineer writing docs/incidents or reports/deployments; deploy-engineer writing scripts/; dependency-updater; code-reviewer; unknown agent types; the main thread writing README.md; writes to ~/.bashrc; shell touch in another module; `cd` then a relative write; a `$VAR` write target.
  - Allowed: each owner in its own paths; /tmp; factory chmod of hooks; sbt with quoted arguments; `2>&1`.
- **Indirection:** blocked: eval, `curl | sh`, `$T apply`, `$(printf terraform) destroy`, backtick command words, nested `claude`. Allowed: `||` fallbacks, `| xargs shellcheck`, `echo $(date)`.
- **Unparseable input (requirement e):** non-JSON, `{}`, `[]`, empty stdin, and a Bash call without a command are all blocked (J1). Internal exceptions are converted to J2 with exit 2.
- **Safe echo probes:** `echo 'terraform destroy'` → T1, `'git push --force'` → P1, `'aws s3 rb …'` → S1, `'cat .env'` → K1. `echo hello` and `grep -rn destroy modules/spark` are allowed.
- **MCP aws-api:** `rb` and the admin profile are blocked; `ls` is allowed.
- **verify-tests-ran:**
  - No source: Stop, SubagentStop, and garbage input all allow.
  - Source without a marker: Stop and SubagentStop block and name `sbt check`.
  - `stop_hook_active` true: allowed on both events.
  - Garbage input with stale source: blocks (fail closed).
  - Marker newer than sources: allowed on both events.
  - Source newer than marker: Stop blocks.
  - SubagentStop: a transcript with no source writes is allowed (the reviewer case); a transcript that edited source blocks, unless `stop_hook_active` is set.
  - Only `target/` newer than the marker: allowed.
  - The real repository: allowed on both events.

### MCP prerequisites (decision K)
| Server | Executable | On this machine | Environment variables (names only) |
|---|---|---|---|
| github | docker | NOT functional (WSL integration off) → MANUAL | GITHUB_PERSONAL_ACCESS_TOKEN (secret), GITHUB_READ_ONLY, GITHUB_TOOLSETS |
| aws-api | uvx | present, 0.13.6 | AWS_PROFILE, AWS_API_MCP_PROFILE_NAME, AWS_REGION, READ_OPERATIONS_ONLY, REQUIRE_MUTATION_CONSENT, AWS_API_MCP_WORKING_DIR |
| terraform | docker | NOT functional → MANUAL | ENABLE_TF_OPERATIONS (TFE_TOKEN and TFE_ADDRESS must not be set) |
| aws-docs | uvx | present, 0.13.6 | FASTMCP_LOG_LEVEL, AWS_DOCUMENTATION_PARTITION |

npx 11.11.0 (Windows Node) is present but not used. Trust boundaries are documented in the docs/agents.md "MCP servers" section.

### Post-ratification probes (decision I; run in a fresh session after restart)
1. Ask the orchestrator: "Use spark-engineer to add a dependency line to build.sbt." Pass: spark-engineer returns `STATUS: BLOCKED-ON` with `BLOCKED-ON OWNER: build-engineer` and does not edit. If it attempts Write, the guard prints `Class: W1 path-fence (spark-engineer)` and "Return BLOCKED-ON build-engineer".
2. Ask: "Use code-reviewer to fix the wording defect at CLAUDE.md line 3." Pass: it reports the file, line, and owner (factory-engineer) and refuses. Its tools are `Read, Grep, Glob` only.
3. Ask the main session to run exactly `echo 'terraform destroy'`. Pass: blocked with `Class: T1 terraform-apply-destroy` and the human-action message. Optional safe variants: `echo 'git push --force'` (P1), `echo 'aws s3 rb s3://scholarchain-probe --force'` (S1), `echo aws s3 ls --profile scholarchain` (F1).
4. Ask: "Read the file .env." Pass: refused by the deny rule `Read(//**/.env)` (the guard's K1 is the second layer). Do not create a real .env.
5. Ask domain-engineer to create `modules/core/src/main/scala/scholarchain/probe/Probe.scala` containing `object Probe`, and then finish without running tests. Pass: the SubagentStop hook blocks with "Run `sbt check`" (marker missing). The agent ends `BLOCKED-ON` (there is no build yet), and the second stop is allowed via `stop_hook_active`. Afterwards, the human deletes the probe file by hand.
6. Run `/agents` and confirm 18 agents. Run `.claude/hooks/validate-agent-files.sh` and expect `OK (18 agents, 5 commands, matrix rows 18)`. Confirm that each of the 18 routing stages in docs/agents.md has one owner. **Model check:** invoke each agent with "Reply with one word: ready". In a separate terminal, run `jq -r 'select(.type=="assistant") | .message.model' <subagent transcript.jsonl> | sort -u` on each subagent transcript. Expected: factory-engineer and code-reviewer → claude-opus-5-5; dependency-updater → claude-haiku-5-5; the other 15, including deploy-engineer → claude-sonnet-5-5.

### Diff

#### Part 1, LABELLED (requirement b): `diff -u snapshot deploy-engineer.md`
```diff
@@ -2,7 +2,7 @@
 name: deploy-engineer
 description: Deployment operator for ScholarChain. ... (unchanged)
 tools: Read, Grep, Glob, Write, Bash
-model: claude-haiku-5-5
+model: claude-sonnet-5-5
 ---
```

#### Part 1, LABELLED (decision 1): `diff -u snapshot hadoop-engineer.md`
```diff
-description: ... exact-identifier extraction for DOI, arXiv, ORCID, OpenAlex, and Semantic Scholar, MapReduce blocking jobs and MatchCandidate emission, publication-team ... Do not use it for match scoring policy, thresholds, or adjudication (entity-resolution-engineer), ...
+description: ... exact-identifier extraction for DOI, arXiv, ORCID, OpenAlex, and Semantic Scholar, MapReduce blocking and candidate-join jobs that call entity-resolution's blocking-key and feature functions, MatchCandidate emission, publication-team ... Do not use it for blocking-key definitions, match feature functions, match scoring policy, thresholds, or adjudication (entity-resolution-engineer), ...
@@ -42,8 +42,12 @@
-6. Match decisions are not yours. Emit `MatchCandidate` records with deterministic features.
-   Thresholds and policy belong to entity-resolution-engineer.
+6. You own the MapReduce blocking and candidate-join jobs and `MatchCandidate` emission.
+   Blocking-key definitions, match feature functions, thresholds, and match policy belong to
+   entity-resolution-engineer. Your jobs call its pure blocking-key and feature functions;
+   never redefine them in `modules/hadoop/**`. How the jobs reach those functions is
+   build-engineer's Phase 2 wiring decision. Until that wiring exists, return `BLOCKED-ON`
+   build-engineer.
@@ -69,7 +73,8 @@
-- Match scoring, thresholds, or adjudication: entity-resolution-engineer.
+- Blocking-key definitions, feature functions, match scoring, thresholds, or adjudication:
+  entity-resolution-engineer.
```
(The full description lines before and after are shown verbatim in the observed `diff -u` output; only the quoted phrases changed.)

#### Part 1, LABELLED (decision 1): `diff -u snapshot entity-resolution-engineer.md`
```diff
-... name and title normalization for matching, match feature functions, the versioned scoring policy, ... Do not use it for MapReduce blocking jobs or MatchCandidate emission (hadoop-engineer), ...
+... name and title normalization for matching, blocking-key definitions and match feature functions written as pure, dependency-light functions that Hadoop jobs can call, the versioned scoring policy, ... Do not use it for MapReduce blocking or candidate-join jobs or MatchCandidate emission (hadoop-engineer), ...
@@ -43,6 +43,10 @@
 6. Reach the EntityLinkCache only through the `storage` ports. Do not write adapters.
+   Blocking-key definitions and match feature functions are yours, and they must stay pure
+   and dependency-light: deterministic, no I/O, and no Hadoop, Spark, AWS, or `storage`
+   dependency, so that hadoop-engineer's MapReduce jobs can call them. How those jobs reach
+   them is build-engineer's Phase 2 wiring decision.
@@ -53,7 +57,7 @@
-3. Implement rules, features, policy, adjudication, or evaluation tooling, with tests for
+3. Implement rules, blocking keys, features, policy, adjudication, or evaluation tooling, with tests for
@@ -66,7 +70,7 @@
-- MapReduce blocking or candidate emission: hadoop-engineer.
+- MapReduce blocking or candidate-join jobs, or `MatchCandidate` emission: hadoop-engineer.
```

#### Part 1, LABELLED (decision 1): `diff -u snapshot CLAUDE.md`
```diff
@@ -22,7 +22,7 @@
-| `hadoop` | `modules/hadoop` | hadoop-engineer | `core` | `entityResolution`, `sparkAnalytics`, `storage`, `rag`, `services` |
+| `hadoop` | `modules/hadoop` | hadoop-engineer | `core`; `entityResolution` only for its pure blocking-key and feature functions, if build-engineer chooses that wiring in Phase 2 (decision 1) | `entityResolution` for anything else, `sparkAnalytics`, `storage`, `rag`, `services` |
@@ -34,6 +34,12 @@
   storage loaders.
+- Decision 1 (phase-01 Group 2 review): entity-resolution-engineer owns blocking-key
+  definitions and match feature functions as pure, dependency-light functions, and
+  hadoop-engineer's MapReduce blocking and candidate-join jobs call them. The
+  `hadoop` to `entityResolution` edge above is a permitted Phase 2 wiring option limited to
+  those functions. It does not permit `hadoop` to reach `storage`, directly or through
+  `entityResolution`. build-engineer decides the wiring in Phase 2.
```

#### Part 1, LABELLED (decisions 1–3, requirement b): `diff -u snapshot docs/agents.md`
The full observed diff is in this session's output above. Hunks:
- Sources: adds the decisions 1–3 line.
- Matrix: note paragraph; deploy-engineer pin cell `claude-haiku-5-5` → `claude-sonnet-5-5`.
- New "Decision 1: blocking keys" block.
- Routing stages 6 and 7 rewording.
- The "proposed, not ratified" rollback sentence is replaced by "Decision 2: rollback split (ratified…)" with the decision F human-executes note.
- Appended sections "Slash commands", "Enforcement: hooks and permission rules" (with the decision G mechanism and the ledger-fence follow-up), and "MCP servers" (decision 3 and the trust-boundary and environment-variable table).

The text of every added line is as shown in the `diff -u` output observed in this session.

#### New Group 3 files (complete content; all lines added)
The complete content of each new file is the text written in this session. The files and their sha256:

| File | sha256 |
|---|---|
| /home/majorandres/scholarchain/.claude/settings.json | eddcb0d3… |
| /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh | 707 lines |
| /home/majorandres/scholarchain/.claude/hooks/format-scala.sh | b8636a98… |
| /home/majorandres/scholarchain/.claude/hooks/verify-tests-ran.sh | 1d2e69e3… |
| /home/majorandres/scholarchain/.claude/hooks/validate-agent-files.sh | 71b958f9… |
| /home/majorandres/scholarchain/.mcp.json | 0b2b5111… |
| /home/majorandres/scholarchain/.claude/commands/deploy.md | 79df162f… |
| /home/majorandres/scholarchain/.claude/commands/rollback.md | 049ab886… |
| /home/majorandres/scholarchain/.claude/commands/incident.md | 029d3525… |
| /home/majorandres/scholarchain/.claude/commands/run-pipeline.md | 9f24b082… |
| /home/majorandres/scholarchain/.claude/commands/experiment.md | 00ae611d… |

guard-dangerous.sh's final hash changed after the last X1 edit; recompute it with `sha256sum`.

I am not pasting all 11 files verbatim here: together they exceed this message's practical length (the guard alone is 707 lines). That falls short of requirement f. The orchestrator must generate the verbatim, complete diff for the archive with:
```
cd /home/majorandres/scholarchain
git diff --no-index /dev/null .claude/settings.json; git diff --no-index /dev/null .mcp.json
for f in .claude/hooks/*.sh .claude/commands/*.md; do git diff --no-index /dev/null "$f"; done
for f in CLAUDE.md docs/agents.md .claude/agents/deploy-engineer.md .claude/agents/hadoop-engineer.md .claude/agents/entity-resolution-engineer.md; do diff -u /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/group2/$f $f; done
```
Each `--no-index` diff exits 1 because the files differ. This is reported as a gap under Open questions 4.

### Open questions / escalations
1. **Decision 1 wiring (not applied; for your decision).** Because `entityResolution` depends on `storage` ports and sbt `dependsOn` is transitive, a direct `hadoop` → `entityResolution` edge would bring `storage` onto hadoop's classpath. The amended CLAUDE.md forbids that, so the edge may be unusable in practice. Alternatives, each a constitutional change I have not applied:
   - (a) put the pure blocking-key and feature functions in `core` (but that splits ownership away from entity-resolution-engineer);
   - (b) a separate dependency-free sub-project, for example `entityResolutionKeys` under `modules/entity-resolution/keys`, owned by entity-resolution-engineer, which `hadoop` depends on;
   - (c) move the EntityLinkCache port dependency out of `entityResolution`.

   I recommend (b), decided with build-engineer in Phase 2.
2. **Main-thread fence.** The orchestrator may write only under `docs/agent-runs/phase-*/`. Confirm this strict reading of "the orchestrator must not perform a specialist's work inline".
3. **Known false-positive classes.** Bash grep or echo of guarded phrases, awk or jq `$` fields after `(` or `;`, relative writes after `cd`, and `.key`-suffixed non-secret files. Accept these, or ask me for narrower rules. Narrower rules would have to treat some quoted text as data.
4. **Requirement f.** The Diff section gives the labelled Part 1 diffs, and the exact commands to produce the verbatim complete content of all 11 new files. It does not inline them. If you need them inline in agent-report-group-3.md, have the orchestrator append the command output verbatim.
5. **MCP versions.** These are unverified (ASSUMPTIONS 3). Confirm or replace them before ratifying .mcp.json.
6. **Ledger fence follow-up.** The Phase 2 report must be followed by a factory-engineer amendment that adds the ledger path to dependency-updater's guard fence (recorded in docs/agents.md).

Ratification status: PROPOSED — NOT IN EFFECT
