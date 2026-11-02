STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01, Group 1 of 3 (invocation 1 of 3). Source: /home/majorandres/scholarchain/docs/agent-runs/phase-01/prompt.md (deliverables 1, 2, 7; decisions A, B, C, D, F, J, L)
FILES CREATED: /home/majorandres/scholarchain/CLAUDE.md, /home/majorandres/scholarchain/docs/agents.md, /home/majorandres/scholarchain/docs/agent-runs/README.md
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain && git log --oneline && find . -path ./.git -prune -o -type f -print`: exit 0
- `cat` of .claude/agents/factory-engineer.md and the phase-00 evidence files: exit 0 (output observed)
- `grep -n '^#'` and `grep -nE 'Use the ... agent'` on the spec README: exit 0
- `ls`/`cat` of the tutorial's CLAUDE.md and docs/agents.md (structure only): exit 0
- Import check `grep -nx '@docs/agents.md' CLAUDE.md`: exit 0, match at line 179
- Seed frontmatter key check (awk plus python3): exit 0
- `python3 -I .../scratchpad/ownership_check.py docs/agents.md`: exit 0
- Matrix transcription diff against spec lines 330 to 347, first attempt: diff exit 1, caused only by CRLF line endings in the spec (`file` reports "CRLF line terminators")
- Same diff with `tr -d '\r'`: exit 0, identical
- `yaml.safe_load` of the seed frontmatter: parsed OK
- `git diff --no-index --stat /dev/null <file>` for each of the three files: stats printed (179, 242, 136 insertions). Per-file exit status not captured; `--no-index` returns 1 whenever files differ.
- `git status --porcelain --untracked-files=all`, `git rev-parse --short HEAD` (1bd830f), `git diff --stat HEAD` (empty): output observed
TEST RESULTS: not run. There is no build or test suite yet; `sbt check` arrives in Phase 2.
VALIDATION RESULTS:
- Import: CLAUDE.md line 179 is exactly `@docs/agents.md`, and the target exists.
- Ownership completeness: 37 path globs parsed, no duplicate globs. 78 probe paths from the spec matrix, the layout (lines 672 to 754), and the phase-named files each resolve to exactly one owner. 0 failures.
- Decision B fence: test-engineer's only glob is `tests/**`. It matches nothing outside `tests/`. Every `modules/<m>/src/test/**` probe resolves to the module owner.
- Matrix: 18 agents. The first four columns are byte-identical to spec lines 330 to 347 after CR stripping.
- Routing: 18 stages, each with exactly one primary agent. All 18 matrix agents appear. No duplicate stage names. No agent is marked "not lifecycle-routed".
- Seed frontmatter (.claude/agents/factory-engineer.md): valid YAML with keys `name`, `description`, `tools` (`Read, Grep, Glob, Write, Edit, Bash`). The `model` field is ABSENT.
- JSON parse, `bash -n`, and executable bits: not applicable. Group 1 has no JSON or shell files.
- `git status --porcelain`: new files are `CLAUDE.md`, `docs/agents.md`, `docs/agent-runs/README.md`, plus the pre-existing untracked `docs/agent-runs/phase-01/prompt.md` (not mine; it was already untracked at session start). No tracked file changed.
ASSUMPTIONS:
1. One-time authorization for docs/agent-runs/README.md. My seed limits my documentation to CLAUDE.md and docs/agents.md, and spec lines 345 and 351 make docs/agent-runs/** human-owned. I accepted this single file because the spec's own Phase 1 work order (line 955, item 7) assigns it to factory-engineer, and decision L assigns it to Group 1. I did not add docs/agent-runs/** to my standing ownership. Refinement R6 in docs/agents.md says the file is human-owned after ratification.
2. Decision L and the decisions block come from docs/agent-runs/phase-01/prompt.md, which is untracked. I relied on it as human-authored because the orchestrator said so. The spec at a139f4a independently supports items 1, 2, and 7.
3. Module dependency edges in CLAUDE.md are my reading of the spec's architecture (lines 206 to 277 and 1363 to 1634). The spec does not list edges explicitly. They are: `entityResolution` to `storage` ports, for the EntityLinkCache; `rag` to `storage` ports; `services` to `rag` and `storage`. The sbt project names come from spec lines 1001 to 1008, mapped to the layout directories (`entityResolution` to `modules/entity-resolution`, `sparkAnalytics` to `modules/spark`). No new modules were invented.
4. Refinements R1 to R5 in docs/agents.md are my path-level refinements of the matrix, which spec line 349 requires ("transcribed and refined"). They are not separately pre-ratified. They take effect only if the human ratifies this file.
5. Routing choices I made where the spec is not explicit:
   - `/run-pipeline` goes to experiment-engineer (spec lines 2013 and 2016). deploy-engineer was the alternative.
   - Rollback is split: inside an active deployment run it goes to deploy-engineer (line 1987); outside a run it goes to incident-responder (line 346).
   - Phase 8 is split between storage-engineer and rag-engineer, following spec lines 1447 to 1462.
6. Model pins are recorded as full IDs, per decision C. I have not checked whether Claude Code 2.1.316 accepts them; that belongs to Group 2.
RISKS:
1. **Decision F conflicts with agent execution roles.** Agents may use only `scholarchain-ro`. Yet deploy-engineer (deploy.sh), incident-responder (rollback.sh), experiment-engineer (EMR runs), and bounded AWS integration tests all need write permissions. docs/agents.md currently resolves this conservatively: any AWS-write step returns BLOCKED-ON to the human. That makes those agents mostly verifiers and reporters in Phases 14 and 15.
2. **The test marker can be faked.** Any agent with Bash or Write could create `.claude/.last-test-run` directly. CLAUDE.md forbids it, but only Group 3 hooks or deny rules can enforce that.
3. **Local settings can widen permissions.** `.claude/settings.local.json` collects the human's "always allow" approvals and may widen permissions beyond the ratified settings.json. Group 3 should make sure deny rules cover the floor, since deny takes precedence.
4. **The ledger split is not enforceable by hooks.** R2 divides the dependency ledger by content (structure versus version values). Only code-reviewer can check this.
5. **Bash bypasses path ownership.** Writer agents with Bash can write outside their ownership through the shell. Path fencing depends on the Group 3 mechanism (decision G).
6. **Forward references.** CLAUDE.md and docs/agents.md name hooks, commands, and scripts that do not exist yet. They are labeled with the phase or group that creates them; the orphan audit after Group 3 must reconfirm them.
MANUAL ACTION REQUIRED:
- Review and ratify or reject the three files, then restart the session after the phase is ratified.
- Decide the escalations listed under "Open questions / escalations" below.
- Record a new toolchain-versions.txt for phase-01. Claude Code is now 2.1.316; phase-00 recorded 2.1.259.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human review of the Group 1 report, then explicit go-ahead for Group 2 (decision L). Phase-01 ratification and session restart come after Group 3.

## Factory Engineer Report

Authority matrix: course specification, upstream 0x1DOCD00D/ScholarChain @ a139f4a, README.md "Agent authority and ownership matrix" (lines 324 to 351), plus phase-01 ratified decisions A to L (docs/agent-runs/phase-01/prompt.md).
Request: phase-01 Group 1. Create CLAUDE.md, docs/agents.md, and docs/agent-runs/README.md.

### Changes
| File | Action | Reason (matrix row / spec citation) |
|---|---|---|
| /home/majorandres/scholarchain/CLAUDE.md | create | Matrix row factory-engineer (line 330). Required content per "Required factory artifacts" (line 359). Phase 1 item 1 (lines 905 to 915). Decisions D (Stop and SubagentStop) and F (AWS profiles). Module boundaries from lines 206 to 277, 670 to 754, 1001 to 1008. |
| /home/majorandres/scholarchain/docs/agents.md | create | Matrix row factory-engineer (line 330). "transcribed and refined" (line 349). Required content (line 360). Phase 1 item 2 (lines 917 to 921). Hub-and-spoke rule (line 290). Control rules (lines 294 to 305). Decisions B and C. Decision F references CLAUDE.md. |
| /home/majorandres/scholarchain/docs/agent-runs/README.md | create | Phase 1 item 7 (lines 955 to 957). No hidden reasoning (line 375). Evidence directory (lines 373, 761). Submission requirements (lines 811 to 816). Evidence set (lines 2788 to 2813). Commit form (lines 2970 to 2974). Decisions J and L (one-time grant; see ASSUMPTIONS 1). |

### Privilege changes
- No tools changed for any agent. No agent files were touched.
- Narrowing (R1): the matrix grants factory-engineer `.claude/**`. docs/agents.md narrows that to the agents, hooks, commands, and settings.json, matching the seed. `.claude/.last-test-run` becomes generated-only and `.claude/settings.local.json` becomes human-local.
- Clarification (decision B): test-engineer's "designated test source trees" means `tests/**` only.
- Clarification (R6): docs/agent-runs/README.md becomes human-owned after ratification. This is not standing factory ownership.
- Execution autonomy: decision F is applied, so AWS-write steps are human-only. This narrows deploy-engineer, incident-responder, and experiment-engineer relative to the matrix wording.

### Floor invariants
No settings.json or hook files were touched. The invariants are not yet enforced by any file; they are only stated in memory.

| Invariant | Status | Enforced by |
|---|---|---|
| Dangerous-command guard | held (not yet built) | Stated in CLAUDE.md "Security invariants". Group 3 builds guard-dangerous.sh. |
| Test-stop hook (Stop and SubagentStop) | held (not yet built) | Stated in CLAUDE.md "Definition of done". Group 3 builds verify-tests-ran.sh. |
| Formatter behavior | held (not yet built) | Group 3 builds format-scala.sh. |
| Secret-read denial | held (not yet built) | Stated in CLAUDE.md. Group 3 adds settings.json deny rules. |
| Terraform apply/destroy denial | held (not yet built) | Stated in CLAUDE.md and the docs/agents.md escalation policy. Group 3 enforces. |
| Destructive AWS denial | held (not yet built) | Stated in CLAUDE.md. Group 3 enforces. |
| Force-push denial | held (not yet built) | Stated in CLAUDE.md. Group 3 enforces. |

### Audits
- **Collision:** 18 unique agent names in the matrix. 18 routing stages with distinct names, each with one primary agent. Agent descriptions, commands, and hook matchers do not exist yet, so they are deferred to Groups 2 and 3.
- **Orphan:** every matrix agent appears in the routing table. Referenced hooks, commands, and scripts are forward references, each labeled with the phase that creates it. Re-audit after Group 3.
- **One-writer-per-artifact:** 78 of 78 probe paths have exactly one owner and no globs are duplicated (method: `/tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/ownership_check.py`). The script parses the docs/agents.md path table, converts each glob to a regex (`**` = any depth, `*` = one segment), applies the Except column, and requires exactly one surviving row per path. R2 (the ledger) is a documented content-level split, not a path split, so the script cannot test it.

### Checks
- JSON parse: not applicable (no JSON in Group 1).
- Shell syntax: not applicable (no scripts).
- Executable bits: not applicable.
- Frontmatter: factory-engineer.md is valid YAML with name, description, and tools, and is missing model. Decision C requires the model field. The amendment belongs to me (.claude/agents/*), but it is a self-amendment, so I will propose it in Group 2 as a diff for human ratification. The same diff should extend floor invariant 2 to SubagentStop (decision D), which the phase-00 human-gate flagged as remaining risk.

### Handoff to Groups 2 and 3
Owned paths and tool intent per agent, as I read them from the spec (the matrix names no tools):
- **build-engineer** (sonnet): owns build.sbt, project/** (structure), .scalafmt.conf, .gitignore, compose files. Tools: Read, Grep, Glob, Write, Edit, Bash for sbt.
- **domain-engineer**, **hadoop-engineer**, **entity-resolution-engineer**, **spark-engineer**, **storage-engineer**, **rag-engineer**, **service-engineer** (all sonnet): each owns its `modules/<m>/**`; rag-engineer also owns `prompts/**`. Tools: Read, Grep, Glob, Write, Edit, Bash for sbt.
- **dataset-engineer** (sonnet): owns `datasets/**`. Tools: Read, Grep, Glob, Write, Edit, Bash for bounded scripts and validation.
- **test-engineer** (sonnet): owns `tests/**` only. Tools: Read, Grep, Glob, Write, Edit, Bash for sbt test. Its writes need a hook fence.
- **code-reviewer** (opus): writes nothing. Tools: Read, Grep, Glob only. The matrix grants no Bash.
- **infra-engineer** (sonnet): owns `infra/terraform/**`, `scripts/**`, `.github/workflows/**`. Tools: Read, Grep, Glob, Write, Edit, Bash for terraform fmt, validate, and plan, `bash -n`, shellcheck, and `aws` with `scholarchain-ro`.
- **deploy-engineer** (haiku): owns `reports/deployments/**` and `reports/releases/**`. Tools: Read, Grep, Glob, Write (reports only), Bash for approved scripts. No Edit.
- **experiment-engineer** (sonnet): owns `experiments/**` and `load-tests/**`. Tools: Read, Grep, Glob, Write, Edit, Bash.
- **documentation-engineer** (sonnet): owns `README.md`, `docs/**` (with the exceptions), `reports/**` (with the exceptions). Tools: Read, Grep, Glob, Write, Edit, Bash for link checks and command replay.
- **incident-responder** (sonnet): owns `docs/incidents/**`. Tools: Read, Grep, Glob, Write, Bash for rollback.sh and read-only inspection.
- **dependency-updater** (haiku): owns version values in the ledger. Tools: Read, Grep, Glob, Edit, Bash for sbt check. No Write.

Other notes for Groups 2 and 3:
- Group 2 must verify whether full model IDs are accepted in agent frontmatter.
- Probe 1 uses spark-engineer and build.sbt, per decision I.
- `/rollback` must route according to the deployment-run versus incident split.
- The guard should also block direct writes to `.claude/.last-test-run`.

### Diff
All three files are new; the complete content of each was written in this session. Line counts: CLAUDE.md 179, docs/agents.md 242, docs/agent-runs/README.md 136 (all lines added). For the full diff, run `git diff --no-index /dev/null <file>` for each path:
- /home/majorandres/scholarchain/CLAUDE.md
- /home/majorandres/scholarchain/docs/agents.md
- /home/majorandres/scholarchain/docs/agent-runs/README.md

### Open questions / escalations
1. **Decision F versus execution roles** (RISKS 1). Ratify the conservative rule (AWS writes are human-only), or approve a narrowly scoped deploy or run profile in a later work order.
2. **R1 to R6 path refinements.** In particular R3: the `reports/` split, and whether the release manifest belongs to deploy-engineer or documentation-engineer, since the Phase 17 wording differs from the matrix. Also R2, the ledger content split.
3. **Routing choice for `/run-pipeline`:** experiment-engineer, or deploy-engineer?
4. **The one-time docs/agent-runs/README.md authorization** (ASSUMPTIONS 1). Please confirm it explicitly in human-gate.md.
5. **Self-amendment of factory-engineer.md** (model pin and SubagentStop) in Group 2. Please confirm you accept me proposing changes to my own definition.

Ratification status: PROPOSED — NOT IN EFFECT
