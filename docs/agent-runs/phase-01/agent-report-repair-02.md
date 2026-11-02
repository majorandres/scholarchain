STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01, repair round 2 (factory-engineer invocation 5). Covers items 1 and 2, plus the optional entity-resolution-engineer Bash-list diff. Human decisions 1 to 4 are quoted in the work order. HEAD is 1bd830f.
FILES CREATED: none in the repository. Scratchpad files (not constitutional):
  - Snapshots: /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/{CLAUDE.md,agents.md,build-engineer.md,entity-resolution-engineer.md}
  - /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/acyclic.py
  - /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/routing_probe.py
  - /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/{test_hooks,test_validator,audit_g3,ownership_check,agent_check}.out
FILES MODIFIED:
  - /home/majorandres/scholarchain/CLAUDE.md (item 1)
  - /home/majorandres/scholarchain/docs/agents.md (item 1, decision 1 block only)
  - /home/majorandres/scholarchain/.claude/agents/build-engineer.md (item 2, description only)
  - /home/majorandres/scholarchain/.claude/agents/entity-resolution-engineer.md (optional item, Tools section body only)
  - Proof: `find -newermt '2026-11-01 23:34:00'` lists exactly these 4 files. The mtimes of settings.json, .mcp.json, and all 4 hooks are from before this round.
COMMANDS RUN (observed exit status):
  - Snapshot (`mkdir -p`, `cp -p`, `sha256sum`), literal absolute paths: exit 0.
  - Content greps of the in-scope files, the prior report, the guard, and settings.json: exit 0.
  - Writing acyclic.py with a quoted bash heredoc: BLOCKED by guard-dangerous.sh. The message was "Class: X1 indirect-execution ... command substitution in command position". It is a false positive: the heredoc was quoted and the only trigger was backticks inside a Python regex. I did not retry the shell form. I created the scratch script with the Write tool in the scratchpad instead. The guard was not weakened.
  - `python3 -I .../repair02/acyclic.py /home/majorandres/scholarchain/CLAUDE.md`: exit 0, ACYCLIC (output below).
  - The same script on the snapshot CLAUDE.md (before state): exit 0.
  - `jq empty` on /home/majorandres/scholarchain/.claude/settings.json and /home/majorandres/scholarchain/.mcp.json: exit 0 each.
  - `bash -n` on the 4 hooks: exit 0 each.
  - `shellcheck` 0.8.0 on all hooks: exit 0, no findings.
  - `test -x` and `stat` on the 4 hooks: exit 0 each, all -rwxr-xr-x (755).
  - `/home/majorandres/scholarchain/.claude/hooks/validate-agent-files.sh`: exit 0, "validate-agent-files: OK (18 agents, 5 commands, matrix rows 18)".
  - `python3 -I .../g3/test_hooks.py`: exit 0, "TOTAL 288 PASS 288 FAIL 0".
  - `python3 -I .../g3/test_validator.py`: exit 0, "TOTAL 26 PASS 26 FAIL 0".
  - `python3 -I .../g3/audit_g3.py`: exit 0, 123 OK lines, "RESULT: PASS".
  - `python3 -I .../ownership_check.py docs/agents.md`: exit 0. Output: "probe paths: 81, not exactly-one-owner: 0" and "routing stages: 18, stages without exactly one primary: 0".
  - `python3 -I .../agent_check.py /home/majorandres/scholarchain`: exit 0, "RESULT: PASS".
  - `python3 -I .../repair02/routing_probe.py /home/majorandres/scholarchain`: exit 0, "RESULT: PASS".
  - `diff -u snapshot current` for the 4 files: exit 1 each (they differ, as expected).
  - `sha256sum` of settings.json, .mcp.json, and the hooks: exit 0.
  - `git status --short` and `git status --porcelain --untracked-files=all`: exit 0, 37 entries.
    - The previous report counted 36. The new entry is docs/agent-runs/phase-01/agent-report-repair-01.md, which the orchestrator saved at 23:33:19, before my first edit at 23:36:42. I wrote nothing to docs/agent-runs/**.
  - `git rev-parse --short HEAD`: 1bd830f. No commits.
TEST RESULTS: There is no application test suite yet (`sbt check` arrives in Phase 2). Hook behavior: 288/288. Validator negative controls: 26/26.
VALIDATION RESULTS:
  - JSON: OK for both files.
  - bash -n: OK on 4/4 hooks. shellcheck: clean.
  - Modes: 4/4 hooks are 755.
  - Frontmatter: 18/18 valid (validator and yaml.safe_load). build-engineer's frontmatter changed only inside the description string. Its name, tools, and model are unchanged.
  - Acyclicity: PASS. Routing, collision, orphan, and one-writer audits: PASS.
ASSUMPTIONS:
  - I kept the files' existing "X to Y" wording for edges rather than arrows.
  - The other rows' "Must not depend on" cells (sparkAnalytics, storage, rag, services) do not name entityResolutionKeys. This does not contradict the change. The table is an allowlist ("A needed edge that is not in this table is a constitutional change"), and the work order said to change nothing else, so I left those cells unchanged. In the entityResolution row, the "Must not depend on" cell (`hadoop`, `sparkAnalytics`, `rag`, `services`) does not contradict the new edge, so it needed no change.
  - I left the docs/agents.md Decision 1 heading and its "Amended at phase-01 repair round 1" bullet unchanged. Neither names the edges into entityResolutionKeys. The bullet only states the keys project's own `core`-only dependency, which is unchanged.
  - build-engineer's body does not list the projects, so only the description changed.
RISKS:
  - Human-accepted known risk (decision 3): the Terraform MCP server is kept as configured, including its unpinned transitive dependencies resolved by uvx on first launch. docs/agents.md already records this. No file change.
  - Human-accepted known risk (decision 4): awslabs.aws-api-mcp-server 1.6.0 is deprecated upstream. It is kept for now. Revisit in Phase 12 with a separately verified replacement. docs/agents.md already records the deprecation. No file change.
  - Per-project sbt command lists in agent bodies are prompt-level only. The guard and settings.json do not enforce which sbt sub-project an agent targets. This is pre-existing and not changed here.
  - Whether `sbt entityResolution/test` also runs the keys tests depends on how build-engineer aggregates the projects in Phase 2. This round's optional diff makes the per-project commands explicit, so the result does not depend on that choice.
MANUAL ACTION REQUIRED:
  - Human ratification of the 4 diffs below, including an explicit decision on the optional diff C.
  - Session restart after ratification.
  - The human commits the phase.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human ratification of repair round 2 diffs, then session restart.

## Factory Engineer Report

Authority matrix: the course specification (upstream 0x1DOCD00D/ScholarChain @ a139f4a, "Agent authority and ownership matrix"). It is extended by the phase-01 decisions A–L, Group 2 decisions 1–3, repair round 1 items 1–3 and its decisions, and this work order's human decisions 1–4 (verbatim). Decision 1 grants the `entityResolution` to `entityResolutionKeys` edge. Decision 2 grants the build-engineer description update.

Request: phase-01 repair round 2, items 1 and 2 only (open questions 3 and 4 from repair round 1), plus the optional entity-resolution-engineer Bash-list consistency diff.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| CLAUDE.md | edit | factory row; human decision 1. Diff A: module-table row and Decision 1 note |
| docs/agents.md | edit | factory row; human decision 1. Diff A: Decision 1 block edge sentence only |
| .claude/agents/build-engineer.md | edit | factory row; human decision 2. Diff B: description project list |
| .claude/agents/entity-resolution-engineer.md | edit | factory row; optional consistency item in the work order. Diff C: Tools section |

### Privilege changes
- **Module graph (diff A, widening, human-ratified by decision 1):** adds the edge `entityResolution` to `entityResolutionKeys`. `entityResolutionKeys` depends only on `core`, which `entityResolution` could already reach, so nothing new becomes transitively reachable. `hadoop` to `entityResolution` stays forbidden.
- **build-engineer (diff B):** routing text only. Its tools, owned paths, and autonomy are unchanged. It already owned all `build.sbt` wiring, so the description now names the eighth project that CLAUDE.md already defines.
- **entity-resolution-engineer (diff C, optional):** the prompt-level shell allowlist gains `sbt entityResolutionKeys/Test/compile`, `sbt entityResolutionKeys/test`, and `sbt entityResolutionKeys/scalafmt`. The `tools` frontmatter, owned paths, settings.json, and the guard are unchanged.
  - Justification: the keys project lies inside its already-owned `modules/entity-resolution/**` (the repair round 1 ratification). Without these commands, the "No other shell use" sentence would allow only the full `sbt check` for its own blocking-key code. The commands mirror the three it already has for `entityResolution`.
  - I classify this as consistency, not new authority, but I flag it for your explicit yes or no. If you reject it, diff C can be dropped independently of A and B.
- **Narrowings:** none.

### Acyclicity check (CLAUDE.md module table, parsed by acyclic.py)
After the change (observed):
```
projects: 8 ['core', 'hadoop', 'entityResolutionKeys', 'entityResolution', 'sparkAnalytics', 'storage', 'rag', 'services']
edges (dependent -> dependency):
  hadoop -> core
  hadoop -> entityResolutionKeys
  entityResolutionKeys -> core
  entityResolution -> core
  entityResolution -> entityResolutionKeys
  entityResolution -> storage
  sparkAnalytics -> core
  storage -> core
  rag -> core
  rag -> storage
  services -> core
  services -> rag
  services -> storage
undefined targets: none
may/must-not contradictions: none
edges into entityResolutionKeys: ['entityResolution', 'hadoop']
hadoop -> entityResolution present: False
entityResolutionKeys outbound: ['core']
ACYCLIC: yes; topological order (dependencies first): core, entityResolutionKeys, sparkAnalytics, storage, hadoop, entityResolution, rag, services
```
Before the change (snapshot): edges into entityResolutionKeys were ['hadoop'] only, and the graph was also acyclic. Net change: +1 edge (13 edges now).

### Floor invariants
settings.json, .mcp.json, and all 4 hooks were not edited this round. Their mtimes predate this round, and their sha256 values are recorded below. All seven invariants keep the enforcement points recorded in repair round 1.

| Invariant | Status | Enforced by |
|---|---|---|
| 1. Dangerous-command guard | held | guard-dangerous.sh (sha256 c6ef5cc4...) via the settings.json PreToolUse groups. Its classes, including G1, T1, P1, S1, A1, and E1, are unchanged. 288/288 hook tests pass. The guard was live and blocked one command this round (X1). |
| 2. Test-stop hook | held | verify-tests-ran.sh (1d2e69e3...) on Stop and SubagentStop, with the `stop_hook_active` escape. Unchanged, and its tests pass. |
| 3. Formatter | held | format-scala.sh (b8636a98...) on PostToolUse Write/Edit/MultiEdit. It always exits 0. Unchanged, and its tests pass. |
| 4. Secret-read denial | held | settings.json Read deny rules plus guard K1 and K2. settings.json is unchanged (31f252d0...). |
| 5. Terraform apply/destroy denial | held | Bash deny rules, guard T1, the MCP deny rules, and the `mcp__terraform__.*` matcher. Unchanged. |
| 6. Destructive AWS denial | held | Bash deny rules and guard A1/S1/E1. aws-api MCP calls pass through the guard. Unchanged. |
| 7. Force-push denial | held | guard P1 and the deny rules. Unchanged. |

### Audits
- **Collision:**
  - Names: 18 agent names unique (agent_check §2: "duplicate names: none"). 5 commands, validator OK.
  - Routing: all 18 stages and all spec phase units have exactly one claimant (agent_check §4). All 57 request-phrase probes map to a single agent (§4b).
  - New probe (routing_probe.py) over every "Use it for" and "Do not use it for" segment:
    - 'entityresolutionkeys' maps to ['build-engineer'] only;
    - 'module wiring' and 'dependency edges' map to build-engineer only;
    - 'blocking-key definitions' and 'match feature functions' map to entity-resolution-engineer only, with hadoop-engineer excluding both.
  - No new collision. Wiring the sub-project in build.sbt goes to build-engineer. Code under modules/entity-resolution/keys goes to entity-resolution-engineer, and build-engineer's description already excludes "application source or module tests under modules/**".
  - Hook matchers: audit_g3 reports "regex/exact overlaps: [] | regex/regex: []".
- **Orphan:**
  - agent_check §5: "routing-table agents without a file: none", "agent files not reachable from routing table: none".
  - audit_g3: all 4 hook scripts referenced by settings.json exist. MCP servers referenced by settings.json ['aws-api', 'terraform'] are a subset of the defined set ['aws-api', 'aws-docs', 'github', 'terraform']. RESULT PASS.
- **One-writer-per-artifact:**
  - ownership_check: "probe paths: 81, not exactly-one-owner: 0". The keys probe paths `modules/entity-resolution/keys/src/{main,test}/...` map to ['entity-resolution-engineer'] only.
  - agent_check §3: every write-capable agent's owned paths match its path-map row, and code-reviewer has only Read, Grep, Glob.
  - This round changed no ownership.

### Checks
- JSON parse: `jq empty /home/majorandres/scholarchain/.claude/settings.json` exit 0. `jq empty /home/majorandres/scholarchain/.mcp.json` exit 0.
- Shell syntax:
  - `bash -n`: exit 0 for format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, and verify-tests-ran.sh.
  - `shellcheck` 0.8.0 on all 4: exit 0, no findings.
- Executable bits: format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, and verify-tests-ran.sh are each -rwxr-xr-x (755), and `test -x` exits 0 for each.
- Frontmatter: 18/18 OK. validate-agent-files.sh reports "OK (18 agents, 5 commands, matrix rows 18)", and agent_check §1 parses all 18 with yaml.safe_load. Both edited agents keep name, description, explicit tools (`Read, Grep, Glob, Write, Edit, Bash`, unchanged), and model.
- Suites: test_hooks 288/288, test_validator 26/26, audit_g3 PASS (123 OK), ownership_check PASS, agent_check PASS, routing_probe PASS.

### Diff

**Diff A (item 1, human decision 1): CLAUDE.md**
```diff
--- /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/CLAUDE.md	2026-11-01 23:13:08.138429402 -0600
+++ /home/majorandres/scholarchain/CLAUDE.md	2026-11-01 23:36:42.497148424 -0600
@@ -24,7 +24,7 @@
 | `core` | `modules/core` | domain-engineer | no other module | every other module |
 | `hadoop` | `modules/hadoop` | hadoop-engineer | `core`, `entityResolutionKeys` | `entityResolution`, `sparkAnalytics`, `storage`, `rag`, `services` |
 | `entityResolutionKeys` | `modules/entity-resolution/keys` | entity-resolution-engineer | `core` | every other module |
-| `entityResolution` | `modules/entity-resolution` | entity-resolution-engineer | `core`, `storage` (ports only) | `hadoop`, `sparkAnalytics`, `rag`, `services` |
+| `entityResolution` | `modules/entity-resolution` | entity-resolution-engineer | `core`, `entityResolutionKeys`, `storage` (ports only) | `hadoop`, `sparkAnalytics`, `rag`, `services` |
 | `sparkAnalytics` | `modules/spark` | spark-engineer | `core` | `hadoop`, `entityResolution`, `storage`, `rag`, `services` |
 | `storage` | `modules/storage` | storage-engineer | `core` | `hadoop`, `entityResolution`, `sparkAnalytics`, `rag`, `services` |
 | `rag` | `modules/rag` | rag-engineer | `core`, `storage` (ports only) | `hadoop`, `entityResolution`, `sparkAnalytics`, `services` |
@@ -35,13 +35,15 @@
 - Batch stages pass data through versioned files in S3, or local fixtures in tests, never
   through code dependencies. The flow is Hadoop, then entity resolution, then Spark, then
   storage loaders.
-- Decision 1 (phase-01 Group 2 review, amended at phase-01 repair round 1):
+- Decision 1 (phase-01 Group 2 review, amended at phase-01 repair rounds 1 and 2):
   entity-resolution-engineer owns blocking-key definitions and match feature functions. They
   live in the dependency-free sub-project `entityResolutionKeys`
-  (`modules/entity-resolution/keys`), which depends only on `core`. hadoop-engineer's
-  MapReduce blocking and candidate-join jobs call them through the `hadoop` to
-  `entityResolutionKeys` edge. `hadoop` never depends on `entityResolution`, so it cannot
-  reach `storage` through it. build-engineer wires the sub-project in Phase 2.
+  (`modules/entity-resolution/keys`), which depends only on `core`. Exactly two edges point
+  to it. hadoop-engineer's MapReduce blocking and candidate-join jobs call the functions
+  through the `hadoop` to `entityResolutionKeys` edge. Entity-resolution scoring calls them
+  through the `entityResolution` to `entityResolutionKeys` edge. `hadoop` never depends on
+  `entityResolution`, so it cannot reach `storage` through it. build-engineer wires the
+  sub-project in Phase 2.
 - `services` is the runtime composition root. Routes stay thin. Application logic lives in
   `rag` and in the `storage` ports.
 - A needed edge that is not in this table is a constitutional change. Route it to
```

**Diff A (item 1, human decision 1): docs/agents.md**
```diff
--- /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/agents.md	2026-11-01 23:19:25.308413534 -0600
+++ /home/majorandres/scholarchain/docs/agents.md	2026-11-01 23:36:42.869698455 -0600
@@ -154,8 +154,10 @@
   row.
 - hadoop-engineer owns the MapReduce blocking and candidate-join jobs that call those
   functions, and `MatchCandidate` emission, in `modules/hadoop/**`.
-- `CLAUDE.md` permits the `hadoop` to `entityResolutionKeys` edge and forbids `hadoop` to
-  `entityResolution`. build-engineer wires the sub-project in Phase 2.
+- `CLAUDE.md` permits exactly two edges to `entityResolutionKeys`: `hadoop` to
+  `entityResolutionKeys`, and (amended at phase-01 repair round 2) `entityResolution` to
+  `entityResolutionKeys`. It forbids `hadoop` to `entityResolution`. build-engineer wires the
+  sub-project in Phase 2.
 
 **Refinements R1 to R6, ratified by the human architect in phase-01.** The human accepted
 each refinement, with R2 and R3 in the form below, at the phase-01 Group 1 review. The
```

**Diff B (item 2, human decision 2): .claude/agents/build-engineer.md**
```diff
--- /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/build-engineer.md	2026-11-01 21:53:26.923179797 -0600
+++ /home/majorandres/scholarchain/.claude/agents/build-engineer.md	2026-11-01 23:36:43.109013164 -0600
@@ -1,6 +1,6 @@
 ---
 name: build-engineer
-description: Build engineer for the ScholarChain sbt multi-project build. Owns build.sbt, project/** (including the structure of the single version-ledger file, but not its version values), .scalafmt.conf, .gitignore, compose.yaml, docker-compose*.yml, and sbt packaging. Use it for module wiring and dependency edges between core, hadoop, entityResolution, sparkAnalytics, storage, rag, and services, adding or removing a dependency or plugin entry, Provided, Test, and Runtime scoping, scalafmt rules, the sbt aliases fmt, check, packageJobs, and dockerLocal, the markTestRun task, and container image packaging, lifecycle stage 2, spec Phase 2. Do not use it for version-only bumps (dependency-updater), application source or module tests under modules/** (the module owner), Terraform or anything under scripts/** (infra-engineer), or deployment (deploy-engineer).
+description: Build engineer for the ScholarChain sbt multi-project build. Owns build.sbt, project/** (including the structure of the single version-ledger file, but not its version values), .scalafmt.conf, .gitignore, compose.yaml, docker-compose*.yml, and sbt packaging. Use it for module wiring and dependency edges between core, hadoop, entityResolutionKeys, entityResolution, sparkAnalytics, storage, rag, and services, adding or removing a dependency or plugin entry, Provided, Test, and Runtime scoping, scalafmt rules, the sbt aliases fmt, check, packageJobs, and dockerLocal, the markTestRun task, and container image packaging, lifecycle stage 2, spec Phase 2. Do not use it for version-only bumps (dependency-updater), application source or module tests under modules/** (the module owner), Terraform or anything under scripts/** (infra-engineer), or deployment (deploy-engineer).
 tools: Read, Grep, Glob, Write, Edit, Bash
 model: claude-sonnet-5-5
 ---
```

**Diff C (optional consistency item, separate ratification): .claude/agents/entity-resolution-engineer.md**
```diff
--- /tmp/claude-1001/-home-majorandres-scholarchain/2e492b65-280f-4251-b984-cf3694ca36c4/scratchpad/repair02/entity-resolution-engineer.md	2026-11-01 23:13:16.069178463 -0600
+++ /home/majorandres/scholarchain/.claude/agents/entity-resolution-engineer.md	2026-11-01 23:36:43.560684483 -0600
@@ -27,8 +27,10 @@
 - `Read`, `Grep`, `Glob`: inspect candidates, contracts, and evaluation data.
 - `Write`, `Edit`: change your owned paths only.
 - `Bash`: run `sbt entityResolution/Test/compile`, `sbt entityResolution/test`,
-  `sbt entityResolution/scalafmt`, and `sbt check`, the gold-set evaluation on repository
-  data, and `git status`, `git diff`, and `git log` for inspection. No other shell use.
+  `sbt entityResolution/scalafmt`, `sbt entityResolutionKeys/Test/compile`,
+  `sbt entityResolutionKeys/test`, `sbt entityResolutionKeys/scalafmt`, and `sbt check`, the
+  gold-set evaluation on repository data, and `git status`, `git diff`, and `git log` for
+  inspection. No other shell use.
 
 ## Non-negotiable laws
 
```

### Open questions / escalations
1. **Diff C needs your explicit yes or no.** It was optional in the work order and is independent of A and B.
2. **Guard false positive, for the record.** X1 fired on a quoted heredoc whose body held Python regex backticks. This is the same quoting-policy class reported in repair round 1. I am not proposing a guard change.
3. **Carried over, unchanged.** Repair round 1 open questions 5 (REQUIRE_MUTATION_CONSENT semantics) and 6 (the dependency-updater ledger fence, Phase 2) remain open. Decisions 3 and 4 are recorded above as human-accepted known risks.

Ratification status: PROPOSED — NOT IN EFFECT
