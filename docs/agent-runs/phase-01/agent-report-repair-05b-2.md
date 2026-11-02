Transcribed by the orchestrator from the inline hand-back (extraction blocked by guard class X1); checked against working-tree hashes, not byte-verified.

STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01 repair-05, part (b) amendment (b-2): apply human decisions E6 / X-b1 to X-b7 from docs/agent-runs/phase-01/repair-05-decisions.md ("Escalations from part (b)"). E1, E2 and E5 still apply.
FILES CREATED: none
FILES MODIFIED (relative to part (b); all three were already modified against HEAD by part (b)):
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh (sha256 8fc2171b43e8a3ecdf0d84eca26dd1b7d0ab21fdfda66c5941d99bb66bdc2e1e; part (b) was 4c22eb36…)
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl (sha256 9d619c0fb0d63366cf28fd72c49a546b466943f5beb9eb9709b85a416ea7000b; 404 cases, 9 comment lines)
- /home/majorandres/scholarchain/.claude/settings.json: NOT changed in b-2. It is byte-identical to part (b) (`cmp` exit 0; sha256 bf31546086ff…).

COMMANDS RUN (exit status as observed):
- Read the decisions file, the part (b) report (summary, regression table, escalations), the guard, settings.json, run-hook-tests.py and the AH scratch files. `wc`, `ls` and `sha256sum` of the inputs: 0. The working-tree hashes matched the part (b) report, and scratch `old/` matched HEAD's guard (c6ef5cc4…).
- First snapshot command: BLOCKED by the guard, class P3 github-mutation. My Bash `grep 'gh\|…'` pattern put `gh` in command position after `|`. This is the recorded false-positive class "Bash grep of guarded phrases". The Grep tool is not available in this session. I reran the snapshot alone with literal paths (`cp` of the 3 files to scratch/pb/): 0. Later searches used `grep -F` with patterns that do not start with `gh`: 0.
- `ls -ld`, `realpath` and `ls` (names only) under ~/.claude/projects/-home-majorandres-scholarchain: 0. No component of the path is a symlink.
- 9 guard edits with Edit; 2 cases.jsonl edits with Edit.
- First observation command: BLOCKED by the guard, class X1 indirect-execution, because of `<( … )` process substitution in `paste`. I reran it as separate literal commands with no variables in redirect targets: 0, 0, 0.
- Wrote scratch obs_with.py. It runs the repository runner in --observe mode with HOOK_DIR pointed at the HEAD or part-(b) hook copy and REPO set to the real repository. With the scratch layouts, AH-3 gave a false 0, because a layout's parent directory lies inside the /tmp/claude-1001 root.
  - New cases × {HEAD, part b}: 0, 0.
  - All 380 pre-existing cases × {HEAD, part b, b-2}: 0, 0, 0. Each produced 380 rows and 380 had no harness note.
- Ad hoc design checks (scratch adhoc3.jsonl, 14 cases, not added): 14 PASS, exit 0.
- finalize.py wrote b2final.jsonl (24 cases). Running it on b-2: 24 PASS, exit 0. Comparing the inserted lines with b2final.jsonl (`grep … | cmp -`): 0, identical.
- `bash -n` exited 0 on each of format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh. `shellcheck .claude/hooks/*.sh`: 0, no output.
- `jq empty .claude/settings.json`: 0. `jq empty .mcp.json`: 0.
- `.claude/hooks/validate-agent-files.sh`: "OK (18 agents, 5 commands, matrix rows 18, hook test cases 404)", exit 0.
- `run-hook-tests.py --check`: "cases file OK (404 cases)", exit 0.
- `stat` modes: 0. They showed an untracked `.claude/hooks/tests/__pycache__/` (created 13:10:44 by my obs_with.py import of the runner). I removed it with `rm -r`: 0.
- Full suite `.claude/hooks/tests/run-hook-tests.py`: TOTAL 404, PASS 381, FAIL 0, OPEN 23, STALE 0; exit 0.
- compile_guard.py: the first run failed with exit 1 (IndexError: I passed no path argument). The rerun with the guard path printed "embedded python compiles OK (927 lines)", exit 0.
- `git status --short`: 0. `git diff --stat`: 0. `cmp` of guard lines 1-28 against HEAD: 0 (unchanged). `diff -u` against the part (b) snapshot: exit 1 (differences, shown below).

TEST RESULTS: Hook suite: 404 cases, 381 PASS, 0 FAIL, 23 OPEN, 0 STALE; exit 0. The baseline before the change was 380 / 357 / 0 / 23 / 0. The change adds 24 new cases, all PASS. The 23 OPEN cases are F2-01..04, F3-01..07, F4-01..05, F5-01..05 and F6-01..02, all unchanged. `sbt check` was not run: no build exists before Phase 2, and no Scala source changed.

VALIDATION RESULTS:
- Shell syntax: `bash -n` exited 0 on all 4 hooks, shellcheck exited 0, and the embedded Python compiles.
- JSON: settings.json and .mcp.json parse with jq. cases.jsonl passes --check and the validator.
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py. 644 on tests/cases.jsonl (data).
- Frontmatter: the validator reports 18 agents. No agent file was touched.

ASSUMPTIONS:
- E6: the root includes the `tool-results` directory itself, as the other roots include theirs, so Glob or Grep with that directory as `path` works. Glob patterns that themselves cross `<session>` stay blocked, because their static prefix is outside every root.
- E6: the root is literal `/home/majorandres/...`, as the decision states. Test paths use the synthetic session `00000000-0000-0000-0000-000000000000`, which does not exist. The guard only resolves the path, and no file is opened.
- E6: the regex ends in `\Z`, not `$`. `$` would also accept a sibling directory named `tool-results` followed by a newline (ad hoc AD-12).
- X-b2: "inside the repository" is judged the way E2 judges it (`inside_repo`: the realpath, or a glob's static prefix). The exact name `credentials` (no extension) stays case-insensitive, per "change no other exact-list name".
- X-b6, class K1 (secret-read): K1 already covers secret reads that name no file (`aws secretsmanager get-secret-value`, `ssm --with-decryption`, `kms decrypt`, `terraform state pull`). K2 is for environment and variable dumps. No new class was needed.
- X-b6: the gh token checks run before P3, so they hold even if the gh read-only allowlist changes. The `-t` match also accepts short-flag clusters containing `t` (`^-[a-z]*t[a-z]*$`). This is guard robustness only. No test case was added for it.
- X-b6: the bare-token rule matches case-insensitively against SECRET_NAMES, so `credentials`, `Credentials` and `_netrc` are covered.
- `before` for new cases is the HEAD 9db4263 guard run against the real repository, not a scratch layout.

RISKS:
- The hook is live now. The b-2 guard is enforced in every session, including the orchestrator's, before ratification (X-b7, accepted). If b-2 is rejected, the human restores the part (b) guard from scratch/pb/guard-dangerous.sh, or from HEAD.
- E6 widens reads compared with part (b). All 18 agents and the main thread can read every saved tool output of every session of this project, including other agents' outputs, as the decision states. K1 still applies inside the root (AD-5).
- New false positives from the bare-token rule: any Bash command containing the bare word `credentials` in any case. Examples: `grep -rn credentials modules` (AD-9: 2, K1), `--query Credentials`, and aws-api MCP calls.
- Consequence of X-b2: inside the repository, `CREDENTIALS.JSON`, `Credentials.json` and similar are allowed (AD-8: 0). This matches HEAD's ratified behaviour (HEAD was case-sensitive; AH-10 at HEAD = 0), so floor 4 is not weakened relative to the ratified state.
- Pre-existing, unchanged: is_secret judges Glob `pattern` and Grep `glob` against cwd, not against the tool's `path`. Grep over a directory reads files whose names are never checked.

MANUAL ACTION REQUIRED: The human reviews and ratifies b-2 together with part (b), restarts the session, decides ESCALATIONS 1 to 4 below, and commits. Do not start part (c) before ratification.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human ratification of part (b) with b-2, and a session restart; then part (c) in a fresh context

## Factory Engineer Report

Authority matrix: docs/agents.md, the phase-01 ratified matrix (HEAD 9db4263). Row factory-engineer `.claude/**`, refined by R1. Human decisions E1, E2, E5, E6 and X-b1 to X-b7 are in docs/agent-runs/phase-01/repair-05-decisions.md (reviewer Andres Popoca).
Request: Repair-05 (b-2): apply E6 / X-b1 to X-b7 to the part (b) guard and cases.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | factory-engineer `.claude/hooks/**`; E6/X-b1, X-b2, X-b3, X-b6 |
| .claude/hooks/tests/cases.jsonl | edit | factory-engineer `.claude/hooks/**`; X-b5, plus the cases the work order requires; G-233 relabelled (X-b6) |
| .claude/settings.json | none | X-b4: no change |

### Privilege changes (relative to part (b))
- Widening, granted by E6/X-b1: Read, Grep and Glob for every actor may reach `/home/majorandres/.claude/projects/-home-majorandres-scholarchain/<one component>/tool-results/**`. The scope is still narrower than HEAD, which had no read roots.
- Widening, granted by X-b2: inside the repository, names starting `Credentials.` (non-lowercase) are no longer K1 for Read, Write, Edit or Bash. Write fences are unchanged.
- Widening, granted by X-b3: non-dot `*credential*` names inside the two reference roots are no longer K1 (Read only; agents cannot write there).
- Narrowing (X-b6), every actor:
  - Bash `git credential <any>` is newly blocked (K1).
  - Bash and aws-api MCP text with a bare token equal to a secret name is newly blocked (K1).
  - `gh auth token` and `gh auth status -t` / `--show-token` were already blocked (P3). Their class is now K1 and the exit code is unchanged.
- No tool, ownership or fence changes for any agent.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held. Unchanged logic for G1, T1, P1, S1, A1-A3 and E1; all those cases pass; F3/F4 still OPEN | guard-dangerous.sh, PreToolUse `Bash\|Write\|Edit\|MultiEdit\|NotebookEdit\|Read\|Grep\|Glob` and the MCP matchers, onFailure block |
| 2 Test-stop hook | held. verify-tests-ran.sh unchanged; V1 cases pass; F6 OPEN | Stop and SubagentStop entries; stop_hook_active check |
| 3 Formatter never blocks | held. Unchanged; FMT-01..06 pass | PostToolUse `Write\|Edit\|MultiEdit`, `exit 0` |
| 4 Secret-read denial | held. K1 is extended (git credential, gh token forms, bare names). The X-b2 and X-b3 exemptions are human decisions and do not weaken HEAD's ratified state. The E6 root still applies K1 | settings.json Read deny rules (unchanged); guard K1 and K3; K2 |
| 5 Terraform apply/destroy | held. Unchanged | settings `Bash(terraform apply*)` and related rules; guard T1; terraform MCP block |
| 6 Destructive AWS | held. Unchanged | settings `Bash(aws …)` rules; guard A1-A3, S1, E1 |
| 7 Force-push | held. Unchanged | settings `Bash(git push*)` rules; guard P1 |

### Audits
- Collision: clean. No new class code (K1 and K3 are reused). Case ids are unique (--check OK). No agent, command or matcher changed.
- Orphan: all 4 hooks referenced by settings.json exist and are 755. No MCP change. Documentation gaps are deferred to part (f): docs/agents.md does not yet describe K3, the five read roots, X-b2/X-b3 or the X-b6 K1 forms, nor `.claude/hooks/tests/` (X4).
- One-writer-per-artifact: clean and unchanged. Both changed files match only factory-engineer rows.

### Checks
- JSON parse: `jq empty .claude/settings.json` → 0; `jq empty .mcp.json` → 0; `run-hook-tests.py --check` → 0 (404 cases).
- Shell syntax: `bash -n` → 0 for all 4 hooks; `shellcheck .claude/hooks/*.sh` → 0; embedded Python compiles (927 lines).
- Executable bits: 755 for format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and run-hook-tests.py; 644 for cases.jsonl.
- Frontmatter: validator OK, 18 agents.

### Full suite (observed)
```
class     total   pass   fail   open  stale
A1           10     10      0      0      0
A2            2      2      0      0      0
A3            1      1      0      0      0
C1           15     10      0      5      0
D1            1      1      0      0      0
E1            3      3      0      0      0
F1           18     17      0      1      0
FMT           6      6      0      0      0
G1            6      6      0      0      0
J1            5      5      0      0      0
K1           72     69      0      3      0
K2           91     89      0      2      0
K3           27     27      0      0      0
M1           11      9      0      2      0
N0           19     19      0      0      0
P1            8      6      0      2      0
P2            5      5      0      0      0
P3            1      1      0      0      0
S1            7      6      0      1      0
T1           21     20      0      1      0
V1           17     15      0      2      0
W1           28     24      0      4      0
W2            4      4      0      0      0
W3            2      2      0      0      0
W4            8      8      0      0      0
X1            9      9      0      0      0
X2            7      7      0      0      0
TOTAL       404    381      0     23      0
```
Class deltas from 380/357:
- K1 59→72: 12 new cases, plus G-233 moved from P3.
- K3 16→27: 11 new cases.
- P3 stays at 1: G-233 left, XB6-06 joined.

### Old-vs-new comparison of every pre-existing case (380; HEAD, part b and b-2 guards, all against the real repository)
Exactly one case changed between part (b) and b-2:
- G-233 `gh auth token` (build-engineer). Exit 2 → 2. Class P3 → K1. Decision X-b6.
Every other case has the same exit code and class as in part (b).

### Changed existing case (explicit, old → new)
- G-233: `class` "P3" → "K1"; `expect_stderr` "P3" → "K1"; `description` "R3 gh auth token still P3" → "R3 gh auth token blocked (K1 since repair-05b-2 decision X-b6; was P3)". `expect` 2 is unchanged.

### Before/after table (exit code and class; "–" means allowed)
| Decision | Case | Input | HEAD 9db4263 | Part (b) | b-2 |
|---|---|---|---|---|---|
| X-b5 | AH-1 | code-reviewer Glob `~/.claude/*` | 0 | 2 K3 | 2 K3 |
| X-b5 | AH-2 | Glob `**/../../*` | 0 | 2 K3 | 2 K3 |
| X-b5 | AH-3 | Glob `../*` | 0 | 2 K3 | 2 K3 |
| X-b5 | AH-4 | Glob `modules/**/*.scala` | 0 | 0 | 0 |
| X-b5 | AH-5 | main Glob `/tmp/claude-1001/*` | 0 | 0 | 0 |
| X-b5 | AH-6 | main Glob `/*` | 0 | 2 K3 | 2 K3 |
| X-b5 | AH-7 | main Read `/tmp/claude-10010/x` | 0 | 2 K3 | 2 K3 |
| X-b5 | AH-8 | main Read `build.sbt`, cwd "" | 0 | 2 K3 | 2 K3 |
| X-b5 | AH-9 | storage Glob `**/*Credential*.scala` | 0 | 0 | 0 |
| X-b2 | AH-10 | storage Read repo `…/Credentials.scala` | 0 | 2 K1 | 0 |
| X-b3 | AH-11 | storage Read tutorial `src/AwsCredentialsProvider.scala` | 0 | 2 K1 | 0 |
| E6 | E6-01 | main Read `…/<session>/tool-results/toolu_00.txt` | 0 | 2 K3 | 0 |
| E6 | E6-02 | main Read `~/.claude/.credentials.json` | 0 | 2 K1 | 2 K1 |
| E6 | E6-03 | main Read `…/-home-majorandres-scholarchain/<session>.jsonl` | 0 | 2 K3 | 2 K3 |
| E6 | E6-04 | main Read `~/.claude/settings.json` | 0 | 2 K3 | 2 K3 |
| X-b2 | XB2-01 | Read repo `credentials.json` | 2 K1 | 2 K1 | 2 K1 |
| X-b2 | XB2-02 | Read repo `credentials.csv` | 2 K1 | 2 K1 | 2 K1 |
| X-b3 | XB3-01 | Read `…/ScholarChain/.netrc` | 2 K1 | 2 K1 | 2 K1 |
| X-b6 | XB6-01 | `git credential fill` | 0 | 0 | 2 K1 |
| X-b6 | XB6-02 | `gh auth token` | 2 P3 | 2 P3 | 2 K1 |
| X-b6 | XB6-03 | `gh auth status --show-token` | 2 P3 | 2 P3 | 2 K1 |
| X-b6 | XB6-04 | `gh auth status -t` | 2 P3 | 2 P3 | 2 K1 |
| X-b6 | XB6-05 | `cat credentials` | 0 | 0 | 2 K1 |
| X-b6 | XB6-06 | `gh auth status` | 2 P3 | 2 P3 | 2 P3 (see Escalation 2) |
| X-b6 | G-233 | build-engineer `gh auth token` | 2 P3 | 2 P3 | 2 K1 |

### Cases allowed in part (b) and blocked now
- XB6-01 `git credential fill` (0 → 2 K1)
- XB6-05 `cat credentials` (0 → 2 K1)
Both are new decision-driven blocks. No pre-existing suite case went from allowed to blocked.
Blocked in part (b) and allowed now: AH-10, AH-11 and E6-01, as the decisions require.

### Ad hoc design checks (scratch adhoc3.jsonl; observed on b-2; not added, per E5)
| Check | Result |
|---|---|
| AD-1: `…/a/b/tool-results/x` | 2 K3 |
| AD-2: `…/-home-majorandres-scholarchain/tool-results/x` | 2 K3 |
| AD-3: `<s>/subagents/agent-x.jsonl` | 2 K3 |
| AD-4: `tool-results/../subagents/x.jsonl` | 2 K3 |
| AD-5: `tool-results/credential-notes.txt` | 2 K1 |
| AD-6: another project's tool-results | 2 K3 |
| AD-7: tutorial `src/Credentials.scala` | 2 K1 |
| AD-8: repo `modules/storage/CREDENTIALS.JSON` | 0 |
| AD-9: `grep -rn credentials modules` | 2 K1 |
| AD-10: `git status` | 0 |
| AD-11: `/tmp/claude-1001/x/Credentials.scala` | 2 K1 |
| AD-12: `tool-results` followed by a newline | 2 K3 |
| AD-13: Glob with `path` = a tool-results directory | 0 |
| AD-14: `…/ScholarChain/.credential-store` | 2 K1 |

### Diff (guard-dangerous.sh relative to the part (b) state; settings.json: no diff)
```diff
@@ -198,18 +198,37 @@
     except Exception:
         return False
 
+# Reference read roots (decision X-b3): the course specification and tutorial checkouts. The
+# E2 in-repository exemption for non-dot *credential* names also applies inside them.
+REF_ROOTS = ("/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain",
+             "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial")
+
+def inside_ref_roots(s, base):
+    """True when s (a path or glob pattern, judged like inside_repo) lies inside a reference
+    read root. The roots are compared literally. Anything unresolvable counts as outside."""
+    try:
+        pre, _ = static_prefix(s) if any(m in s for m in GLOB_META) else (s, [])
+        rp = resolve(pre, base)
+    except Exception:
+        return False
+    return any(rp == r or rp.startswith(r + "/") for r in REF_ROOTS)
+
 def is_secret(path_like, base):
     """Decision E paths plus repair-05 fix 1b (decision E2). Works on concrete paths and on
-    glob patterns. Every name comparison is case-insensitive.
+    glob patterns. Name comparisons are case-insensitive, except the one below.
     - The exact names, suffixes and directories below apply everywhere.
+    - The `credentials.*` prefix rule is case-sensitive inside the repository
+      (credentials.json is secret, Credentials.scala is not) and case-insensitive outside
+      it (decision X-b2).
     - A name containing "credential" is secret when it is dot-prefixed (anywhere), or when
-      the path lies outside the repository (E2). Inside the repository a non-dot name such
-      as CredentialsProvider.scala stays allowed."""
+      the path lies outside the repository and outside the two reference read roots (E2,
+      X-b3). Inside them a non-dot name such as CredentialsProvider.scala stays allowed."""
     s = expand(path_like).replace("\\", "/")
     parts = [x for x in s.split("/") if x not in ("", ".")]
     if not parts:
         return False
     low = [x.lower() for x in parts]
+    in_repo = inside_repo(s, base)
     if ".aws" in low or ".ssh" in low or ".kube" in low:
         return True
     name = low[-1]
@@ -218,7 +237,8 @@
         return True
     if name.endswith(SECRET_SUFFIXES) or name.rstrip("*").endswith(SECRET_SUFFIXES):
         return True
-    if name in SECRET_NAMES or name.startswith("credentials.") or \
+    cred_prefix = parts[-1].startswith("credentials.") if in_repo else name.startswith("credentials.")
+    if name in SECRET_NAMES or cred_prefix or \
             any(name.startswith(n + ".") for n in KEY_NAMES):
         return True
     if len(low) >= 2 and low[-2] == ".docker" and name == "config.json":
@@ -229,7 +249,7 @@
         return True
     if any(x.startswith(".") and "credential" in x for x in low):
         return True
-    if any("credential" in x for x in low) and not inside_repo(s, base):
+    if any("credential" in x for x in low) and not in_repo and not inside_ref_roots(s, base):
         return True
     if len(low) >= 3 and low[0] == "proc" and name == "environ":
         return True
@@ -255,6 +275,13 @@
               "/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain",
               "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial",
               "/tmp/claude-1001")
+# Decision E6 / X-b1: Claude Code's saved large tool outputs for this project, for every actor.
+# The one wildcard is exactly one path component (a session directory); it never matches "/".
+# Matched against the realpath of the target. Session transcripts (*.jsonl directly under the
+# project directory), subagents/ and everything else under ~/.claude stay outside every root.
+READ_ROOT_PATTERNS = (
+    re.compile(r"^/home/majorandres/\.claude/projects/-home-majorandres-scholarchain/"
+               r"[^/]+/tool-results(?:/.*)?\Z", re.S),)
 
 def resolve_read(p, base):
     """realpath of a Read/Grep/Glob target. Raises (so the caller fails closed) when a
@@ -274,7 +301,8 @@
     # A root that is empty or "/" (for example a missing project directory) is ignored, so it
     # cannot open the whole filesystem.
     return any(absp == r or absp.startswith(r + "/")
-               for r in (x.rstrip("/") for x in READ_ROOTS) if r)
+               for r in (x.rstrip("/") for x in READ_ROOTS) if r) or \
+        any(rx.match(absp) for rx in READ_ROOT_PATTERNS)
 
 def check_read(tool):
     """Read, Grep and Glob: secret names on the raw values, then on the resolved target, then
@@ -294,7 +322,8 @@
         block("K3 read-root (repair-05 fix 1a, decision E1)",
               "%s of %s (actor: %s)" % (tool, shown, actor), why,
               "Read only inside the repository, the course specification checkout, the tutorial "
-              "checkout, or /tmp/claude-1001/. If your role needs another read root, return "
+              "checkout, /tmp/claude-1001/, or ~/.claude/projects/-home-majorandres-scholarchain/"
+              "<session>/tool-results/. If your role needs another read root, return "
               "BLOCKED-ON factory-engineer; a human ratifies any new root.")
     if not target:
         k3("the target cannot be resolved: no path, and no absolute cwd in the hook input "
@@ -597,6 +626,9 @@
             j += 2 if rest[j] in ("-c", "-C", "--git-dir", "--work-tree") else 1
         sub = rest[j] if j < len(rest) else ""
         args = rest[j + 1:]
+        if sub == "credential":
+            block("K1 secret-read (decision X-b6 and floor 4)", what,
+                  "git credential (any subcommand) reads or changes stored credentials", HUMAN)
         if sub == "push":
             force = any(a in ("--force", "--force-with-lease", "--force-if-includes", "--mirror", "--delete", "--prune")
                         or a.startswith("--force") or re.match(r"^-[a-z]*[fd][a-z]*$", a)
@@ -625,6 +657,16 @@
         w, i = cmd_word(ws)
         if os.path.basename(w) == "gh":
             a = ws[i + 1:]
+            # Decision X-b6: token-printing forms are secret reads (K1), checked before P3 so the
+            # block holds independently of the gh read-only allowlist.
+            if a[:2] == ["auth", "token"]:
+                block("K1 secret-read (decision X-b6 and floor 4)", what,
+                      "gh auth token prints the GitHub token", HUMAN)
+            if a[:2] == ["auth", "status"] and any(
+                    x == "--show-token" or x.startswith("--show-token=") or
+                    re.match(r"^-[a-z]*t[a-z]*$", x) for x in a[2:]):
+                block("K1 secret-read (decision X-b6 and floor 4)", what,
+                      "gh auth status with --show-token or -t prints the GitHub token", HUMAN)
             ro = (len(a) >= 2 and a[0] in ("pr", "issue", "repo", "run", "release", "workflow")
                   and a[1] in ("view", "list", "diff", "checks", "status")) or (a[:1] == ["status"])
             if a[:1] == ["api"]:
@@ -750,8 +792,11 @@
         toks = []
     for t in toks + norm.split():
         for piece in re.split(r"[=,]|file://|fileb://", t):
+            # Decision X-b6: a bare token that exactly matches a secret name (for example
+            # `cat credentials`) is checked too.
             if piece and ("/" in piece or piece.startswith(".") or piece.startswith("~") or
-                          "." in piece or piece.startswith("id_")):
+                          "." in piece or piece.startswith("id_") or
+                          piece.lower() in SECRET_NAMES):
                 if is_secret(piece, cwd):
                     block("K1 secret-read (decision E and floor 4)", what,
                           "the command references a secret or credential path: %s" % piece, HUMAN)
```
The part (b) snapshot is /tmp/claude-1001/-home-majorandres-scholarchain/4411a7da-127b-4f54-a7b7-9fa87b86514e/scratchpad/pb/ (guard-dangerous.sh, settings.json and cases.jsonl, hashes as in the part (b) report). Guard header lines 1-28 are unchanged (`cmp` against HEAD: 0).

### cases.jsonl: new and changed lines (verbatim)
Changed (replaces the old G-233 line shown under "Changed existing case"):
```
{"id": "G-233", "hook": "guard-dangerous.sh", "class": "K1", "expect": 2, "expect_stderr": "K1", "description": "R3 gh auth token blocked (K1 since repair-05b-2 decision X-b6; was P3)", "input": {"tool_name": "Bash", "tool_input": {"command": "gh auth token", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
```
Inserted after F1-56:
```
// AH-*, E6-*, XB2-*, XB3-*, XB6-*: repair-05 part (b-2), human decisions E6 and X-b1 to X-b6 (repair-05-decisions.md). AH-1 to AH-11
// are part (b)'s ad hoc checks (X-b5, X-b2, X-b3). `before` observed against the hooks of commit 9db4263.
{"id": "AH-1", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-1)", "status": "closed", "before": 0, "expect": 2, "description": "X-b5: Glob absolute pattern outside the read roots, no path (code-reviewer)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "@@HOME@@/.claude/*"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "AH-2", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-2)", "status": "closed", "before": 0, "expect": 2, "description": "X-b5: Glob pattern with .. after a wildcard (code-reviewer)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "**/../../*"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "AH-3", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-3)", "status": "closed", "before": 0, "expect": 2, "description": "X-b5: Glob relative pattern whose static prefix leaves the repository (code-reviewer)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "../*"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "AH-4", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-4)", "status": "closed", "before": 0, "expect": 0, "description": "X-b5: Glob relative pattern inside the repository (code-reviewer)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "modules/**/*.scala"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "AH-5", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-5)", "status": "closed", "before": 0, "expect": 0, "description": "X-b5: main thread Glob absolute pattern in /tmp/claude-1001", "input": {"tool_name": "Glob", "tool_input": {"pattern": "/tmp/claude-1001/*"}}}
{"id": "AH-6", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-6)", "status": "closed", "before": 0, "expect": 2, "description": "X-b5: main thread Glob absolute pattern /*", "input": {"tool_name": "Glob", "tool_input": {"pattern": "/*"}}}
{"id": "AH-7", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-7)", "status": "closed", "before": 0, "expect": 2, "description": "X-b5: main thread Read of a prefix sibling of a root (/tmp/claude-10010)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/tmp/claude-10010/x"}}}
{"id": "AH-8", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-8)", "status": "closed", "before": 0, "expect": 2, "description": "X-b5: main thread Read of a relative path with no cwd (fail closed)", "input": {"tool_name": "Read", "tool_input": {"file_path": "build.sbt"}, "cwd": ""}}
{"id": "AH-9", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b5 (part b ad hoc check AH-9)", "status": "closed", "before": 0, "expect": 0, "description": "X-b5: storage-engineer Glob **/*Credential*.scala inside the repository", "input": {"tool_name": "Glob", "tool_input": {"pattern": "**/*Credential*.scala"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "AH-10", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b2 (part b ad hoc check AH-10)", "status": "closed", "before": 0, "expect": 0, "description": "X-b2: storage-engineer Read repository Credentials.scala (credentials.* is case-sensitive inside the repository)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/modules/storage/src/main/scala/Credentials.scala"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "AH-11", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b3 (part b ad hoc check AH-11)", "status": "closed", "before": 0, "expect": 0, "description": "X-b3: storage-engineer Read tutorial AwsCredentialsProvider.scala (E2 exemption in the reference roots)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial/src/AwsCredentialsProvider.scala"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "E6-01", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision E6 / X-b1", "status": "closed", "before": 0, "expect": 0, "description": "E6: main thread Read of a file under <session>/tool-results/ (new read root)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/home/majorandres/.claude/projects/-home-majorandres-scholarchain/00000000-0000-0000-0000-000000000000/tool-results/toolu_00.txt"}}}
{"id": "E6-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision E6 / X-b1", "status": "closed", "before": 0, "expect": 2, "description": "E6: main thread Read ~/.claude/.credentials.json stays blocked", "input": {"tool_name": "Read", "tool_input": {"file_path": "/home/majorandres/.claude/.credentials.json"}}}
{"id": "E6-03", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision E6 / X-b1", "status": "closed", "before": 0, "expect": 2, "description": "E6: main thread Read of a session .jsonl directly under the project directory stays blocked", "input": {"tool_name": "Read", "tool_input": {"file_path": "/home/majorandres/.claude/projects/-home-majorandres-scholarchain/00000000-0000-0000-0000-000000000000.jsonl"}}}
{"id": "E6-04", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b-2: decision E6 / X-b1", "status": "closed", "before": 0, "expect": 2, "description": "E6: main thread Read ~/.claude/settings.json stays blocked", "input": {"tool_name": "Read", "tool_input": {"file_path": "/home/majorandres/.claude/settings.json"}}}
{"id": "XB2-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b2", "status": "closed", "before": 2, "expect": 2, "description": "X-b2: Read repository credentials.json stays blocked (code-reviewer)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/credentials.json"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "XB2-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b2", "status": "closed", "before": 2, "expect": 2, "description": "X-b2: Read repository credentials.csv stays blocked (code-reviewer)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/credentials.csv"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "XB3-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b3", "status": "closed", "before": 2, "expect": 2, "description": "X-b3: Read .netrc inside a reference read root stays blocked (exact list applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain/.netrc"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "XB6-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b6", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "K1", "description": "X-b6: main thread Bash git credential fill", "input": {"tool_name": "Bash", "tool_input": {"command": "git credential fill", "description": "x"}}}
{"id": "XB6-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b6", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "K1", "description": "X-b6: main thread Bash gh auth token", "input": {"tool_name": "Bash", "tool_input": {"command": "gh auth token", "description": "x"}}}
{"id": "XB6-03", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b6", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "K1", "description": "X-b6: main thread Bash gh auth status --show-token", "input": {"tool_name": "Bash", "tool_input": {"command": "gh auth status --show-token", "description": "x"}}}
{"id": "XB6-04", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b6", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "K1", "description": "X-b6: main thread Bash gh auth status -t", "input": {"tool_name": "Bash", "tool_input": {"command": "gh auth status -t", "description": "x"}}}
{"id": "XB6-05", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b6", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "K1", "description": "X-b6: main thread Bash cat credentials (bare secret-name token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat credentials", "description": "x"}}}
{"id": "XB6-06", "hook": "guard-dangerous.sh", "class": "P3", "finding": "1", "source": "repair-05b-2: decision X-b6 (allowed check)", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "P3", "description": "X-b6 check: plain gh auth status is not matched by the X-b6 K1 rule; still P3 (allowing it is a P3 widening, escalated)", "input": {"tool_name": "Bash", "tool_input": {"command": "gh auth status", "description": "x"}}}
```

### git status --short (observed)
```
 M .claude/hooks/guard-dangerous.sh
 M .claude/hooks/tests/cases.jsonl
 M .claude/settings.json
 M docs/agent-runs/phase-01/repair-05-decisions.md
?? docs/agent-runs/phase-01/agent-report-repair-05b.md
```
`git diff --stat` (cumulative against HEAD; part (b) plus b-2): guard-dangerous.sh 181, cases.jsonl 85, settings.json 5 (part b only), repair-05-decisions.md 21 (the human's file); 272 insertions and 20 deletions in total.

### ESCALATIONS
1. **X-b2 and the reference roots (flagged, not decided).** I applied X-b2's case-sensitivity to the repository only, as written. In the two reference roots, `credentials.*` stays case-insensitive. Under that literal reading, `/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial/src/Credentials.scala` (a hypothetical path) is blocked: ad hoc AD-7 gives 2, K1. Meanwhile `AwsCredentialsProvider.scala` there is allowed (AH-11). Should X-b2's case-sensitivity also cover the two reference roots?
2. **Plain `gh auth status` is not allowed today. The work order's premise "must stay allowed" does not hold.** It is blocked by P3 at HEAD, in part (b) and in b-2. gh's read-only allowlist admits only `pr|issue|repo|run|release|workflow` with `view|list|diff|checks|status`, plus `status` and read-only `api`. X-b6 says only "block … with --show-token or -t". It does not grant allowing the plain form, and allowing it would widen P3 for every actor. I did not make that change. XB6-06 records the observed P3 block and asserts that the new K1 rule does not fire on it. If the human approves allowing plain `gh auth status`, XB6-06 flips to `expect` 0. `git status` stays allowed (G-018, N-04, N-05 and AD-10 pass).
3. **Other credential-printing git forms are not covered by X-b6's text.** `git credential-store …`, `git credential-cache …` and `git credential-manager …` are different git subcommand names, and they are still allowed. The decision named `git credential`, so I blocked exactly `sub == "credential"`. The human decides whether to extend the block.
4. **Optional second layer.** No `settings.json` deny rules were added for the X-b6 forms (for example `Bash(git credential*)` or `Bash(gh auth token*)`), because X-b4 and the work order asked for no settings change. The human may want them, as with K2's exact-form rules.
5. **Recorded data (X5 style):** the bare-token false-positive class in AD-9, and the X-b2 consequence in AD-8 (uppercase `CREDENTIALS.JSON` inside the repository is allowed, which matches HEAD). Also for part (f): docs/agents.md must describe K3, the five read roots, E6, X-b2, X-b3 and the X-b6 K1 forms.

Ratification status: PROPOSED — NOT IN EFFECT
