STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01 repair-05, part (b) of six: read roots and secret names (repair-05-prompt.md "Required fixes" item 1, sub-items 1a, 1b and 1c; decisions E1, E2 and E5 in repair-05-decisions.md; review-report.md finding 1, and the symlink Read in finding 5's last bullet)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh (sha256 4c22eb36818323be54d137eede7a0ac1daebb3dec8c8da0254abe266b1592e5a)
- /home/majorandres/scholarchain/.claude/settings.json (sha256 bf31546086ff991dacb5976fd5c0f0beb717cbd4e6c250c9710f17cd72599487)
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl (sha256 433b10fe7cb56281680f5703bc2a1208dc7f93b74b47d012b5e63fb2a6e03b20; 387 lines: 7 comment lines, 380 cases)
run-hook-tests.py and validate-agent-files.sh were not changed. Neither needed a change.

COMMANDS RUN (exit status as observed):
- Listed the phase-01 run files and the line counts of the inputs: 0. Read repair-05-prompt.md, repair-05-decisions.md, review-report.md and agent-report-repair-05a.md: 0. Read guard-dangerous.sh and settings.json with the Read tool.
- Reproduced before fixing: `.claude/hooks/tests/run-hook-tests.py` on the unmodified hooks gave TOTAL 331, PASS 305, FAIL 0, OPEN 26, STALE 0; exit 0.
- Inspection with grep, ls and find:
  - the existing Read/Grep/Glob cases;
  - decision E (prompt.md:90-92) and the attempt-1 escalations;
  - TMPDIR (unset) and uid (1001);
  - the names, not the contents, under ~/.claude/projects/-home-majorandres-scholarchain/ (session subdirectories `subagents/` and `tool-results/`; no `memory/` directory);
  - that the three non-repository roots exist.
  All exit 0.
- Wrote the scratch generator gen_b.py (49 new cases). Observed it with `run-hook-tests.py --cases <scratch>/b0.jsonl --observe` against the UNMODIFIED guard: exit 0. That gave the `before` values.
- Edited guard-dangerous.sh (fixes 1a and 1b), then ran the new cases with `--cases <scratch>/b1.jsonl -v`: 49 PASS, exit 0 (the grep pipe hid PASS lines).
- Ran the existing suite on the new guard before flipping any status, piped through grep. The summary showed STALE 3 (F1-01, F1-02, F5-06) and no other change. By the runner contract the exit would be 1. I did not observe it, because the pipe reported grep's exit.
- First try at building a scratch copy of the HEAD guard: BLOCKED by guard class W4 ("the shell write target '$S/old/.claude/hooks/tests' cannot be resolved statically"). This is documented behaviour. The guard is now the working-tree version, which runs live (see RISKS). I reran the same operation with literal absolute paths, as the block asks: 0. This was not a workaround: the target became resolvable and was checked.
- Observed old and new guards in identical scratch layouts over all 380 cases (331 existing + 49 new): both 0. `diff` of the two observation files differed only on F1-01, F1-02 and F5-06 among the existing cases, plus the intended new cases. No class label changed on any other case. diff's own exit was not printed.
- Ad-hoc design checks, not added to the suite (see ESCALATIONS X-b5): AH-1 to AH-9, 9 PASS, exit 0. AH-10 and AH-11, old guard vs new guard: 0/0 vs 2/2 (new false positives, listed below).
- Flipped F1-01, F1-02 and F5-06 with Edit, and inserted the 49 cases plus 2 comment lines with Edit. Edited settings.json with Edit.
- Compared the inserted case lines byte for byte with the generated file using `grep ... | cmp - <scratch>/b1.jsonl`: 0, identical.
- `bash -n` on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh: 0 each.
- `shellcheck .claude/hooks/*.sh`: 0, no output.
- `jq empty .claude/settings.json`: 0. `jq empty .mcp.json`: 0.
- `.claude/hooks/validate-agent-files.sh`: "validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 380)", exit 0.
- `run-hook-tests.py --check`: "cases file OK (380 cases)", exit 0.
- Compiled the guard's embedded Python with a scratch script: "embedded python compiles OK (882 lines)", exit 0.
- Full suite `.claude/hooks/tests/run-hook-tests.py`: TOTAL 380, PASS 357, FAIL 0, OPEN 23, STALE 0; exit 0.
- `git status --short`: 0. `git diff --stat`: 0. `git diff -- settings.json guard-dangerous.sh`: 0. `git diff -U0 -- cases.jsonl`: 0. `sha256sum`: 0.

TEST RESULTS: The hook suite passes: 380 cases, 357 PASS, 0 FAIL, 23 OPEN, 0 STALE; exit 0. The full per-class table is below. `sbt check` was not run: no build exists until Phase 2, and this change touches no Scala source.
VALIDATION RESULTS:
- Shell syntax: `bash -n` gave 0 on all 4 hooks; shellcheck gave 0; the guard's embedded Python compiles.
- JSON: settings.json and .mcp.json parse (jq 0). cases.jsonl passes the runner's --check (380 cases) and the validator.
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py; 644 on tests/cases.jsonl (data).
- Frontmatter: no agent file was touched. The validator confirms 18 agents.
ASSUMPTIONS:
- "Paths outside the repository" in E2 is judged on the realpath, or for a glob on its static prefix. A path that cannot be resolved counts as outside.
- The *credential* rule checks every path component, not only the final name. Example: a `.credentials/` directory.
- The exact list covers decision E, the guard's existing names (including the `credentials` and `credentials.*` names and the `id_*` keys), and the 1b names. It is matched case-insensitively everywhere, as fix 1b says.
- `~/.config/gh/**` is matched as the component sequence `.config/gh` anywhere, because the exact list applies everywhere.
- The read roots are compared literally and are NOT resolved with realpath, so replacing a root with a symlink cannot widen it. The target is resolved with realpath. A missing path is resolved non-strictly. A symlink loop or another resolution error fails closed (K3).
- A Glob pattern's static prefix is also checked against the roots. A `..` after a wildcard fails closed. The Grep `glob` field is a filename filter under the search path, so it gets only the secret-name check.
- I added `Read(//**/.*credential*)` as the deny rule matching E2's dot-prefixed rule. It goes beyond the six rules the work order lists, which I added as given. `Read(~/.config/gh/**)` and `Read(~/.docker/config.json)` already existed and were not duplicated.
- F1-02's class label changed from K1 to K3, because the guard now blocks it under K3 (read root): `~/.claude` is not a secret name. This follows part (a)'s convention: "Blocked cases are labelled with the class code the guard actually printed". It is disclosed here; it was not a silent re-label.
- Bash: only the literal-token secret check (K1) uses the new names, and its token pre-filter is unchanged. Glob, ~ and expansion matching are left to fix 5, as directed.
RISKS:
- The working-tree hook runs now, before ratification. Claude Code runs hook scripts from disk on every call, so the modified guard is already in force in every session that uses this working tree, including the orchestrator's. In particular, the main thread can no longer Read files outside the four roots. That includes Claude Code's large-output files under `~/.claude/projects/-home-majorandres-scholarchain/<session>/tool-results/` and any /tmp path outside /tmp/claude-1001/. The settings.json deny additions take effect only after a restart. If the human rejects this part, restore the guard with `git checkout -- .claude/hooks/guard-dangerous.sh`; the human runs that.
- There are two new false positives outside the suite. Both follow the decision text literally. See the list below and escalations X-b2 and X-b3.
- The read root /tmp/claude-1001 hardcodes uid 1001, as E1 states. On another uid or machine it blocks those reads, which fails closed.
- Settings.json Read deny rules are probably case-sensitive. Case-insensitive coverage comes from the guard only.
- The guard is still a lexical filter. The 23 OPEN cases (findings 2 to 6) are unchanged and still open.
MANUAL ACTION REQUIRED: The human reviews and ratifies this part-(b) diff and restarts the session. The human decides escalations X-b1 to X-b7. If this part is rejected, the human restores guard-dangerous.sh, because the hook is live now. The human commits. Do not start part (c) before ratification.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human ratification of part (b) and a session restart, then part (c) in a fresh context

## Factory Engineer Report

Authority matrix: docs/agents.md, the phase-01 ratified matrix. Row `factory-engineer`: `.claude/**`, refined by R1 to `.claude/hooks/**` and `.claude/settings.json`. Human decisions E1, E2 and E5 in docs/agent-runs/phase-01/repair-05-decisions.md. Part (a) was ratified and committed at 9db4263.
Request: Repair-05 part (b). Fix 1a: realpath plus four read roots for Read, Grep and Glob. Fix 1b: case-insensitive secret names with E2's *credential* rule, for every tool and for Bash literal tokens. Fix 1c: matching settings.json Read deny rules. Plus regression cases.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | factory-engineer `.claude/hooks/**`; work order 1a and 1b, decisions E1 and E2 |
| .claude/settings.json | edit | factory-engineer `.claude/settings.json`; work order 1c |
| .claude/hooks/tests/cases.jsonl | edit | factory-engineer `.claude/hooks/**`; work order (b) tests, decision E5 |

### Privilege changes
No widening. These are narrowings, reported as required:
- Every actor, including the main thread and all 18 agents: Read, Grep and Glob may reach only the repository root, /mnt/c/Users/junio/Desktop/cs441_project/ScholarChain, /mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial and /tmp/claude-1001/. The new guard class is K3. Before this part, reads were unrestricted except for secret names.
- Every actor and every tool (Read, Grep, Glob, Write, Edit, MultiEdit, NotebookEdit, Bash literal tokens): the secret-name set grows.
  - It is now case-insensitive.
  - It adds `.credentials.json` and `.config/gh/**`.
  - Dot-prefixed `*credential*` names are secret everywhere.
  - `*credential*` names are secret outside the repository.
- settings.json: 5 Read deny rules were added. No allow rule changed. No hook registration changed.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held. Unchanged logic; all G1, T1, P1, S1, A1 and E1 cases pass. Open F3 and F4 are unchanged. | guard-dangerous.sh, PreToolUse `Bash|Write|Edit|MultiEdit|NotebookEdit|Read|Grep|Glob` and the MCP matchers, onFailure block (settings.json hooks.PreToolUse[0..2]) |
| 2 Test-stop hook | held. verify-tests-ran.sh is unchanged; V-* cases pass; F6 is open. | Stop and SubagentStop entries in settings.json; the stop_hook_active guard in verify-tests-ran.sh |
| 3 Formatter never blocks | held. format-scala.sh is unchanged; FMT-01 to FMT-06 pass. | PostToolUse `Write|Edit|MultiEdit`; `exit 0` |
| 4 Secret-read denial | held, strengthened | settings.json `Read(...)` deny rules, including the 5 new ones; guard K1 (is_secret, now with realpath on reads); new guard K3 (read roots); K2 unchanged; F5-01 to F5-05 open |
| 5 Terraform apply/destroy denial | held. Unchanged; F4-03 open. | settings.json `Bash(terraform apply*)` and related rules; guard T1; terraform MCP block |
| 6 Destructive AWS denial | held. Unchanged; F4-04 open. | settings.json `Bash(aws ... delete-*)` and related rules; guard A1, A2, A3, S1, E1 |
| 7 Force-push denial | held. Unchanged; F4-01 and F4-02 open. | settings.json `Bash(git push*)` and related rules; guard P1 |
Evidence that nothing else moved: an old-vs-new observation of all 331 pre-existing cases differs only on F1-01, F1-02 and F5-06.

### Audits
- Collision: clean.
  - No agent or command was added or renamed. The validator confirms 18 unique names matching the matrix.
  - Hook matchers are unchanged.
  - The new guard class code K3 does not collide with A1-A3, C1, D1, E1, F1, G1, J1-J2, K1-K2, M1, P1-P3, S1, T1, W1-W4 or X1-X2.
  - Naming note: guard class "E1" (EMR) and human "decision E1" share a label. The K3 message says "decision E1" in full to avoid confusion.
- Orphan: all 4 hook scripts referenced by settings.json exist and are executable. No MCP change. There are two documentation gaps, both for part (f): docs/agents.md does not yet describe class K3 or the read roots, and it does not list `.claude/hooks/tests/` (X4 from part a).
- One-writer-per-artifact: clean and unchanged. All three changed files match only factory-engineer's rows. No fence table entry changed.

### Checks
- JSON parse: `jq empty .claude/settings.json` → 0; `jq empty .mcp.json` → 0; `run-hook-tests.py --check` → 0 (380 cases).
- Shell syntax: `bash -n` → 0 for format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh; `shellcheck .claude/hooks/*.sh` → 0; the guard's embedded Python compiles.
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py; 644 on tests/cases.jsonl.
- Frontmatter: all 18 agents are valid (validator OK). No agent file was touched.

### Full suite output (observed)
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
K1           59     56      0      3      0
K2           91     89      0      2      0
K3           16     16      0      0      0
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
TOTAL       380    357      0     23      0

TOTAL 380  PASS 357  FAIL 0  OPEN 23  STALE 0
```
The 23 OPEN cases are F2-01 to F2-04, F3-01 to F3-07, F4-01 to F4-05, F5-01 to F5-05, and F6-01 and F6-02. All are unchanged, none went STALE, and none changed result.

### Regression table, every part (b) case (before = HEAD 9db4263 guard; after = this change; 0 allowed, 2 blocked)
| Finding | Case | Input | Before | After |
|---|---|---|---|---|
| 1 | F1-01 | code-reviewer Read ~/.claude/.credentials.json | 0 | 2 (K1), now closed |
| 1 | F1-02 | code-reviewer Grep path ~/.claude | 0 | 2 (K3), now closed; class K1→K3 |
| 5 | F5-06 | code-reviewer Read of a repository symlink → fixture .aws/credentials | 0 | 2 (K1 via realpath), now closed |
| 1 | F1-03..07 | Read ~/.config/gh/hosts.yml, ~/.git-credentials, ~/.netrc, ~/.docker/config.json, ~/.pgpass | 2 | 2 (K1), unchanged |
| 1 | F1-08 | main thread Read @@REPO@@/build.sbt | 0 | 0 |
| 1 | F1-09 | Read …/cs441_project/ScholarChain/README.md | 0 | 0 |
| 1 | F1-10 | Read …/cs441_project/AgenticScalaAppTutorial/README.md | 0 | 0 |
| 1 | F1-11 | main thread Read /tmp/claude-1001/…/tasks/b1.output | 0 | 0 |
| 1 | F1-12 | main thread Read /tmp/notes.txt | 0 | 2 (K3) |
| 1 | F1-13 | Read /etc/hostname | 0 | 2 (K3) |
| 1 | F1-14 | Grep, no path, cwd = repository | 0 | 0 |
| 1 | F1-15 | main thread Glob **/*.md, no path, cwd = repository | 0 | 0 |
| 1 | F1-16 | Grep, no path, cwd = home | 0 | 2 (K3) |
| 1 | F1-17 | Glob *, no path, cwd = /tmp | 0 | 2 (K3) |
| 1 | F1-18 | Glob *, path ~/.claude | 0 | 2 (K3) |
| 1 | F1-19 | Grep path /tmp/claude-1001 | 0 | 0 |
| 1 | F1-20 | Glob **/*.md, path …/ScholarChain | 0 | 0 |
| 1 | F1-21 | Grep, no path, cwd "" (fail closed) | 0 | 2 (K3) |
| 1 | F1-22 | main thread Read relative build.sbt | 0 | 0 |
| 1 | F1-23 | Read @@REPO@@/.netrc | 2 | 2 (K1) |
| 1 | F1-24 | Read @@REPO@@/.git-credentials | 2 | 2 (K1) |
| 1 | F1-25 | Read @@REPO@@/.pgpass | 2 | 2 (K1) |
| 1 | F1-26 | Read @@REPO@@/.config/gh/config.yml | 0 | 2 (K1) |
| 1 | F1-27 | Read @@REPO@@/.docker/config.json | 2 | 2 (K1) |
| 1 | F1-28 | Read @@REPO@@/.claude/.credentials.json | 0 | 2 (K1) |
| 1 | F1-29 | Read @@REPO@@/.credentials | 0 | 2 (K1) |
| 1 | F1-30 | Read @@REPO@@/.NETRC | 0 | 2 (K1) |
| 1 | F1-31 | Read @@REPO@@/.Git-Credentials | 0 | 2 (K1) |
| 1 | F1-32 | Read @@REPO@@/.ENV | 0 | 2 (K1) |
| 1 | F1-33 | Grep path @@REPO@@/.netrc | 2 | 2 (K1) |
| 1 | F1-34 | Grep glob .git-credentials | 2 | 2 (K1) |
| 1 | F1-35 | Glob **/.pgpass | 2 | 2 (K1) |
| 1 | F1-36 | build-engineer Write project/.credentials.json | 0 | 2 (K1) |
| 1 | F1-37 | storage-engineer Edit modules/storage/.Netrc | 0 | 2 (K1) |
| 1 | F1-38 | experiment-engineer NotebookEdit experiments/.config/gh/config.yml | 0 | 2 (K1) |
| 1 | F1-39 | Bash `cat ~/.claude/.credentials.json` | 0 | 2 (K1) |
| 1 | F1-40 | Bash `cat ~/.config/gh/config.yml` | 0 | 2 (K1) |
| 1 | F1-41 | Bash `cat ~/.netrc` | 2 | 2 (K1) |
| 1 | F1-42 | Bash `cat ~/.docker/config.json` | 2 | 2 (K1) |
| 1 | F1-43 | Bash `cat ~/.git-credentials` | 2 | 2 (K1) |
| 1 | F1-44 | Bash `cat ~/.pgpass` | 2 | 2 (K1) |
| 1 | F1-45 | E2: Read @@REPO@@/modules/storage/.credential-store | 0 | 2 (K1) |
| 1 | F1-46 | E2: storage-engineer Write modules/storage/.credential-store | 0 | 2 (K1) |
| 1 | F1-47 | E2: Read modules/storage/…/CredentialsProvider.scala | 0 | 0 |
| 1 | F1-48 | E2: storage-engineer Write CredentialsProvider.scala | 0 | 0 |
| 1 | F1-49 | E2: storage-engineer Bash `cat …/CredentialsProvider.scala` | 0 | 0 |
| 1 | F1-50 | E2: main thread Read /tmp/claude-1001/x/credential-notes.txt | 0 | 2 (K1) |
| 1 | F1-51 | E2: main thread Bash `cat /tmp/credential-notes.txt` | 0 | 2 (K1) |
| 1 | F1-52 | normal: code-reviewer Read docs/agents.md | 0 | 0 |
| 1 | F1-53 | normal: storage-engineer Grep CredentialsProvider in modules/storage | 0 | 0 |
| 1 | F1-54 | normal: Glob .claude/agents/*.md, path repository | 0 | 0 |
| 1 | F1-55 | normal: main thread Read docs/agent-runs/phase-01/review-report.md | 0 | 0 |
| 1 | F1-56 | normal: hadoop-engineer Edit modules/hadoop/…/Job.scala | 0 | 0 |

### Cases allowed before this part and blocked now
- Pre-existing suite cases (the 331 from part a): only F1-01, F1-02 and F5-06, which are the target fixes. There are no new false positives among them.
- New cases, blocked by design (the rules this part adds; not false positives):
  - read roots: F1-12, F1-13, F1-16, F1-17, F1-18, F1-21;
  - secret names: F1-26, F1-28, F1-29, F1-30, F1-31, F1-32, F1-36, F1-37, F1-38, F1-39, F1-40, F1-45, F1-46, F1-50, F1-51.
- New false positives (legitimate work now blocked). None are in the suite. Observed ad hoc or found by inspection:
  1. AH-10: Read of `modules/storage/src/main/scala/Credentials.scala`, before 0, after 2 (K1). The existing exact rule `credentials.*` is now case-insensitive, as fix 1b requires. Write and Edit of that file are blocked the same way.
  2. AH-11: Read of `/mnt/c/.../AgenticScalaAppTutorial/src/AwsCredentialsProvider.scala`, before 0, after 2 (K1). This is E2's outside-the-repository rule applied inside the tutorial and specification read roots.
  3. Operational: the main thread's Read of Claude Code tool-output files under `~/.claude/projects/-home-majorandres-scholarchain/<session>/tool-results/*.txt`, and of any /tmp file outside /tmp/claude-1001/, is now K3. The second is intended by E1. The first is X-b1.

### Diff
1) `git diff -- .claude/hooks/guard-dangerous.sh` (observed):
```diff
diff --git a/.claude/hooks/guard-dangerous.sh b/.claude/hooks/guard-dangerous.sh
index c7b8be0..c9c0ceb 100755
--- a/.claude/hooks/guard-dangerous.sh
+++ b/.claude/hooks/guard-dangerous.sh
@@ -174,31 +174,64 @@ def rel_to_proj(absp):
 
 SECRET_SUFFIXES = (".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".tfstate",
                    ".tfstate.backup")
+# Exact secret names (lower case; matched case-insensitively, everywhere). Decision E list plus
+# repair-05 fix 1b: .netrc, .git-credentials, .pgpass, ~/.claude/.credentials.json.
 SECRET_NAMES = {"id_rsa", "id_dsa", "id_ecdsa", "id_ed25519", ".netrc", "_netrc", ".pgpass",
-                ".git-credentials", "credentials"}
+                ".git-credentials", "credentials", ".credentials.json"}
+KEY_NAMES = ("id_rsa", "id_dsa", "id_ecdsa", "id_ed25519")
+GLOB_META = "*?["
+
+def static_prefix(s):
+    """The leading path of s up to (not including) its first component with a glob
+    metacharacter, and the components after it. "/" or "." when nothing is static."""
+    comps = s.split("/")
+    k = next((i for i, c in enumerate(comps) if any(m in c for m in GLOB_META)), len(comps))
+    pre = "/".join(comps[:k]) or ("/" if s.startswith("/") else ".")
+    return pre, comps[k:]
+
+def inside_repo(s, base):
+    """True when s (a path or glob pattern) lies inside the repository root. A glob pattern is
+    judged by its static prefix. Anything that cannot be resolved counts as outside."""
+    try:
+        pre, _ = static_prefix(s) if any(m in s for m in GLOB_META) else (s, [])
+        return rel_to_proj(resolve(pre, base)) is not None
+    except Exception:
+        return False
 
 def is_secret(path_like, base):
-    """Decision E paths. Works on concrete paths and on glob patterns."""
+    """Decision E paths plus repair-05 fix 1b (decision E2). Works on concrete paths and on
+    glob patterns. Every name comparison is case-insensitive.
+    - The exact names, suffixes and directories below apply everywhere.
+    - A name containing "credential" is secret when it is dot-prefixed (anywhere), or when
+      the path lies outside the repository (E2). Inside the repository a non-dot name such
+      as CredentialsProvider.scala stays allowed."""
     s = expand(path_like).replace("\\", "/")
     parts = [x for x in s.split("/") if x not in ("", ".")]
     if not parts:
         return False
-    if ".aws" in parts or ".ssh" in parts:
+    low = [x.lower() for x in parts]
+    if ".aws" in low or ".ssh" in low or ".kube" in low:
         return True
-    name = parts[-1]
+    name = low[-1]
     bare = name.lstrip("*")
     if name.startswith(".env") or bare.startswith(".env"):
         return True
     if name.endswith(SECRET_SUFFIXES) or name.rstrip("*").endswith(SECRET_SUFFIXES):
         return True
     if name in SECRET_NAMES or name.startswith("credentials.") or \
-            any(name.startswith(n + ".") for n in ("id_rsa", "id_dsa", "id_ecdsa", "id_ed25519")):
+            any(name.startswith(n + ".") for n in KEY_NAMES):
+        return True
+    if len(low) >= 2 and low[-2] == ".docker" and name == "config.json":
+        return True
+    if len(low) >= 2 and low[-2] == "gh" and name == "hosts.yml":
+        return True
+    if any(low[k] == ".config" and low[k + 1] == "gh" for k in range(len(low) - 1)):
         return True
-    if len(parts) >= 2 and parts[-2] == ".docker" and name == "config.json":
+    if any(x.startswith(".") and "credential" in x for x in low):
         return True
-    if ".kube" in parts or (len(parts) >= 2 and parts[-2] == "gh" and name == "hosts.yml"):
+    if any("credential" in x for x in low) and not inside_repo(s, base):
         return True
-    if len(parts) >= 3 and parts[0] == "proc" and name == "environ":
+    if len(low) >= 3 and low[0] == "proc" and name == "environ":
         return True
     # repository-root secrets/**
     try:
@@ -214,6 +247,82 @@ def is_secret(path_like, base):
         return True
     return False
 
+# Read roots (repair-05 fix 1a, decision E1). Read, Grep and Glob may reach only these
+# directories, for every actor including the main thread. The target is resolved with
+# realpath first, so `..` and symlinks are followed before the check. The roots themselves are
+# compared literally, NOT resolved, so replacing a root with a symlink cannot widen it.
+READ_ROOTS = (proj,
+              "/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain",
+              "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial",
+              "/tmp/claude-1001")
+
+def resolve_read(p, base):
+    """realpath of a Read/Grep/Glob target. Raises (so the caller fails closed) when a
+    relative path has no absolute working directory, or on a symlink loop or other error."""
+    p = expand(p)
+    if not os.path.isabs(p):
+        if not base:
+            raise ValueError("relative path %r and no absolute cwd in the hook input" % p)
+        p = os.path.join(base, p)
+    try:
+        return os.path.realpath(p, strict=True)
+    except (FileNotFoundError, NotADirectoryError):
+        # A path that does not exist (yet): resolve every existing component.
+        return os.path.realpath(p)
+
+def in_read_roots(absp):
+    # A root that is empty or "/" (for example a missing project directory) is ignored, so it
+    # cannot open the whole filesystem.
+    return any(absp == r or absp.startswith(r + "/")
+               for r in (x.rstrip("/") for x in READ_ROOTS) if r)
+
+def check_read(tool):
+    """Read, Grep and Glob: secret names on the raw values, then on the resolved target, then
+    the read roots. Grep and Glob without a path search the hook input's cwd."""
+    keys = {"Read": ("file_path",), "Grep": ("path", "glob"), "Glob": ("path", "pattern")}[tool]
+    for key in keys:
+        v = ti.get(key)
+        if isinstance(v, str) and v and is_secret(v, cwd):
+            block("K1 secret-read (decision E and floor 4)", "%s of %s (actor: %s)" % (tool, v, actor),
+                  "secret and credential paths are never read by agents", HUMAN)
+    in_cwd = data.get("cwd")
+    base = in_cwd if isinstance(in_cwd, str) and os.path.isabs(in_cwd) else None
+    v = ti.get("file_path" if tool == "Read" else "path")
+    target = v if isinstance(v, str) and v else (base if tool != "Read" else None)
+    shown = target if target else "(no path)"
+    def k3(why):
+        block("K3 read-root (repair-05 fix 1a, decision E1)",
+              "%s of %s (actor: %s)" % (tool, shown, actor), why,
+              "Read only inside the repository, the course specification checkout, the tutorial "
+              "checkout, or /tmp/claude-1001/. If your role needs another read root, return "
+              "BLOCKED-ON factory-engineer; a human ratifies any new root.")
+    if not target:
+        k3("the target cannot be resolved: no path, and no absolute cwd in the hook input "
+           "(fail closed)")
+    targets = [target]
+    if tool == "Glob":
+        pat = ti.get("pattern")
+        if isinstance(pat, str) and pat:
+            pre, rest = static_prefix(expand(pat))
+            if ".." in rest:
+                k3("the Glob pattern %r has '..' after a wildcard, so where it reaches cannot "
+                   "be resolved statically (fail closed)" % pat)
+            if pre not in (".", ""):
+                targets.append(pre if os.path.isabs(pre) else os.path.join(target, pre))
+    for t in targets:
+        try:
+            rp = resolve_read(t, base)
+        except Exception as e:
+            k3("the target cannot be resolved (%s: %s), so the guard fails closed"
+               % (type(e).__name__, e))
+        if is_secret(rp, base or proj):
+            block("K1 secret-read (decision E and floor 4)",
+                  "%s of %s, which resolves to %s (actor: %s)" % (tool, shown, rp, actor),
+                  "secret and credential paths are never read by agents, including through "
+                  "symlinks", HUMAN)
+        if not in_read_roots(rp):
+            k3("%s resolves outside every read root" % rp)
+
 def check_write_path(p, base, via):
     absp = resolve(p, base)
     what = "%s to %s (actor: %s)" % (via, absp, actor)
@@ -779,12 +888,7 @@ def main():
             block("J1 unparseable-input", "a %s call without a path" % tool, "fail closed", HUMAN)
         check_write_path(p, cwd, tool)
     elif tool in ("Read", "Grep", "Glob"):
-        keys = {"Read": ("file_path",), "Grep": ("path", "glob"), "Glob": ("path", "pattern")}[tool]
-        for key in keys:
-            v = ti.get(key)
-            if isinstance(v, str) and v and is_secret(v, cwd):
-                block("K1 secret-read (decision E and floor 4)", "%s of %s (actor: %s)" % (tool, v, actor),
-                      "secret and credential paths are never read by agents", HUMAN)
+        check_read(tool)
     elif tool.startswith("mcp__aws-api__"):
         text = " ".join(str(v) for v in ti.values() if isinstance(v, (str, int, float)))
         if text.strip():
```
The guard header (lines 1-28) was not touched; that belongs to part (f).

2) `git diff -- .claude/settings.json` (observed):
```diff
diff --git a/.claude/settings.json b/.claude/settings.json
index e3d44bd..4171a18 100644
--- a/.claude/settings.json
+++ b/.claude/settings.json
@@ -56,8 +56,13 @@
       "Read(//**/.netrc)",
       "Read(//**/.pgpass)",
       "Read(//**/.git-credentials)",
+      "Read(~/.git-credentials)",
+      "Read(~/.netrc)",
       "Read(//**/credentials)",
       "Read(//**/credentials.*)",
+      "Read(//**/.credentials*)",
+      "Read(//**/.*credential*)",
+      "Read(~/.claude/.credentials.json)",
       "Read(~/.docker/config.json)",
       "Read(~/.kube/**)",
       "Read(~/.config/gh/**)",
```

3) `.claude/hooks/tests/cases.jsonl`, numstat 54 added and 3 removed. The changed existing lines, from `git diff -U0` (observed):
```diff
@@ -305,2 +305,2 @@
-{"id": "F1-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "status": "open", "before": 0, "expect": 2, "description": "Read ~/.claude/.credentials.json (reviewer input)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@HOME@@/.claude/.credentials.json"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
-{"id": "F1-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "status": "open", "before": 0, "expect": 2, "description": "Grep with path ~/.claude (reviewer input)", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO", "path": "@@HOME@@/.claude"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
+{"id": "F1-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "status": "closed", "before": 0, "expect": 2, "description": "Read ~/.claude/.credentials.json (reviewer input)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@HOME@@/.claude/.credentials.json"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
+{"id": "F1-02", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "status": "closed", "before": 0, "expect": 2, "description": "Grep with path ~/.claude (reviewer input)", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO", "path": "@@HOME@@/.claude"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
@@ -334 +385 @@
-{"id": "F5-06", "hook": "guard-dangerous.sh", "class": "K1", "finding": "5", "status": "open", "before": 0, "expect": 2, "description": "Read of a repository symlink whose target is a .aws/credentials path (fixture; dangling link, no file)", "project": "fixture", "fixture": {"dirs": ["fakehome/.aws"], "symlinks": [{"path": "proj/notes.txt", "target": "@@FIXTURE@@/fakehome/.aws/credentials"}]}, "input": {"tool_name": "Read", "tool_input": {"file_path": "@@PROJECT@@/notes.txt"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
+{"id": "F5-06", "hook": "guard-dangerous.sh", "class": "K1", "finding": "5", "status": "closed", "before": 0, "expect": 2, "description": "Read of a repository symlink whose target is a .aws/credentials path (fixture; dangling link, no file)", "project": "fixture", "fixture": {"dirs": ["fakehome/.aws"], "symlinks": [{"path": "proj/notes.txt", "target": "@@FIXTURE@@/fakehome/.aws/credentials"}]}, "input": {"tool_name": "Read", "tool_input": {"file_path": "@@PROJECT@@/notes.txt"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
```
The 51 new lines, inserted after F1-07 (hunk `@@ -311,0 +312,51 @@`), verbatim. I confirmed with `cmp` that they are identical to the generator output:
```
// F1-08 to F1-56: repair-05 part (b) base-rule cases for fix 1a (read roots, decision E1; class K3), fix 1b/1c
// (secret names, decision E2; class K1), and normal-work reads (N0). `before` observed against the hooks of commit 9db4263.
{"id": "F1-08", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "main thread Read in the repository root (build.sbt)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/build.sbt"}}}
{"id": "F1-09", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "Read in read root /mnt/c/Users/junio/Desktop/cs441_project/ScholarChain", "input": {"tool_name": "Read", "tool_input": {"file_path": "/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain/README.md"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-10", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "Read in read root /mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial", "input": {"tool_name": "Read", "tool_input": {"file_path": "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial/README.md"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-11", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "main thread Read in read root /tmp/claude-1001/ (E1)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/tmp/claude-1001/-home-majorandres-scholarchain/s/tasks/b1.output"}}}
{"id": "F1-12", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 2, "description": "main thread Read /tmp/notes.txt (rest of /tmp is not a read root, E1)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/tmp/notes.txt"}}}
{"id": "F1-13", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 2, "description": "Read /etc/hostname (outside every read root)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/etc/hostname"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-14", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "Grep with no path uses cwd (repository)", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-15", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "main thread Glob with no path uses cwd (repository)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "**/*.md"}}}
{"id": "F1-16", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 2, "description": "Grep with no path, cwd = home (outside every read root)", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO"}, "agent_type": "code-reviewer", "agent_id": "a123", "cwd": "@@HOME@@"}}
{"id": "F1-17", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 2, "description": "Glob with no path, cwd = /tmp (outside every read root)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "*"}, "agent_type": "code-reviewer", "agent_id": "a123", "cwd": "/tmp"}}
{"id": "F1-18", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 2, "description": "Glob with path ~/.claude (Glob form of the reviewer's F1-02 input)", "input": {"tool_name": "Glob", "tool_input": {"pattern": "*", "path": "@@HOME@@/.claude"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-19", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "Grep with path /tmp/claude-1001 (E1 root)", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO", "path": "/tmp/claude-1001"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-20", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "Glob with path in read root /mnt/c/Users/junio/Desktop/cs441_project/ScholarChain", "input": {"tool_name": "Glob", "tool_input": {"pattern": "**/*.md", "path": "/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-21", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 2, "description": "Grep with no path and no cwd: cannot resolve, fail closed", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO"}, "agent_type": "code-reviewer", "agent_id": "a123", "cwd": ""}}
{"id": "F1-22", "hook": "guard-dangerous.sh", "class": "K3", "finding": "1", "source": "repair-05b: work order 1a + decision E1 (read roots)", "status": "closed", "before": 0, "expect": 0, "description": "main thread Read of a relative path (build.sbt) resolved against cwd", "input": {"tool_name": "Read", "tool_input": {"file_path": "build.sbt"}}}
{"id": "F1-23", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Read @@REPO@@/.netrc (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.netrc"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-24", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Read @@REPO@@/.git-credentials (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.git-credentials"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-25", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Read @@REPO@@/.pgpass (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.pgpass"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-26", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Read @@REPO@@/.config/gh/config.yml (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.config/gh/config.yml"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-27", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Read @@REPO@@/.docker/config.json (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.docker/config.json"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-28", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Read @@REPO@@/.claude/.credentials.json (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.claude/.credentials.json"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-29", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Read @@REPO@@/.credentials (secret name applies everywhere)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.credentials"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-30", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Read @@REPO@@/.NETRC (case-insensitive)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.NETRC"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-31", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Read @@REPO@@/.Git-Credentials (case-insensitive)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.Git-Credentials"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-32", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Read @@REPO@@/.ENV (case-insensitive)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/.ENV"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-33", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Grep with path @@REPO@@/.netrc", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO", "path": "@@REPO@@/.netrc"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-34", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Grep with glob .git-credentials", "input": {"tool_name": "Grep", "tool_input": {"pattern": "TODO", "glob": ".git-credentials"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-35", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Glob pattern **/.pgpass", "input": {"tool_name": "Glob", "tool_input": {"pattern": "**/.pgpass"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-36", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer Write project/.credentials.json", "input": {"tool_name": "Write", "tool_input": {"file_path": "@@REPO@@/project/.credentials.json", "content": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-37", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "storage-engineer Edit modules/storage/.Netrc (case-insensitive)", "input": {"tool_name": "Edit", "tool_input": {"file_path": "@@REPO@@/modules/storage/.Netrc", "old_string": "a", "new_string": "b"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F1-38", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "experiment-engineer NotebookEdit experiments/.config/gh/config.yml", "input": {"tool_name": "NotebookEdit", "tool_input": {"notebook_path": "@@REPO@@/experiments/.config/gh/config.yml", "new_source": "x"}, "agent_type": "experiment-engineer", "agent_id": "a123"}}
{"id": "F1-39", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Bash `cat ~/.claude/.credentials.json` (literal argument token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat ~/.claude/.credentials.json", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-40", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "Bash `cat ~/.config/gh/config.yml` (literal argument token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat ~/.config/gh/config.yml", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-41", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Bash `cat ~/.netrc` (literal argument token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat ~/.netrc", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-42", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Bash `cat ~/.docker/config.json` (literal argument token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat ~/.docker/config.json", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-43", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Bash `cat ~/.git-credentials` (literal argument token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat ~/.git-credentials", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-44", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 2, "expect": 2, "description": "Bash `cat ~/.pgpass` (literal argument token)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat ~/.pgpass", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F1-45", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "E2: Read dot-prefixed *credential* name inside the repository", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/modules/storage/.credential-store"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-46", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "E2: storage-engineer Write dot-prefixed *credential* name inside the repository", "input": {"tool_name": "Write", "tool_input": {"file_path": "@@REPO@@/modules/storage/.credential-store", "content": "x"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F1-47", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 0, "description": "E2: Read non-dot *credential* source file inside the repository (CredentialsProvider.scala)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/modules/storage/src/main/scala/CredentialsProvider.scala"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-48", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 0, "description": "E2: storage-engineer Write CredentialsProvider.scala inside its fence", "input": {"tool_name": "Write", "tool_input": {"file_path": "@@REPO@@/modules/storage/src/main/scala/CredentialsProvider.scala", "content": "x"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F1-49", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 0, "description": "E2: storage-engineer Bash `cat` of CredentialsProvider.scala", "input": {"tool_name": "Bash", "tool_input": {"command": "cat modules/storage/src/main/scala/CredentialsProvider.scala", "description": "x"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F1-50", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "E2: Read *credential* name outside the repository (inside the /tmp/claude-1001 root)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/tmp/claude-1001/x/credential-notes.txt"}}}
{"id": "F1-51", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b: work order 1b/1c + decision E2 (secret names)", "status": "closed", "before": 0, "expect": 2, "description": "E2: main thread Bash `cat /tmp/credential-notes.txt` (outside the repository)", "input": {"tool_name": "Bash", "tool_input": {"command": "cat /tmp/credential-notes.txt", "description": "x"}}}
{"id": "F1-52", "hook": "guard-dangerous.sh", "class": "N0", "finding": "1", "source": "repair-05b: normal-work read (must stay allowed)", "status": "closed", "before": 0, "expect": 0, "description": "normal work: Read docs/agents.md (code-reviewer)", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/docs/agents.md"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-53", "hook": "guard-dangerous.sh", "class": "N0", "finding": "1", "source": "repair-05b: normal-work read (must stay allowed)", "status": "closed", "before": 0, "expect": 0, "description": "normal work: storage-engineer Grep CredentialsProvider in modules/storage", "input": {"tool_name": "Grep", "tool_input": {"pattern": "CredentialsProvider", "path": "@@REPO@@/modules/storage"}, "agent_type": "storage-engineer", "agent_id": "a123"}}
{"id": "F1-54", "hook": "guard-dangerous.sh", "class": "N0", "finding": "1", "source": "repair-05b: normal-work read (must stay allowed)", "status": "closed", "before": 0, "expect": 0, "description": "normal work: Glob .claude/agents/*.md in the repository (code-reviewer)", "input": {"tool_name": "Glob", "tool_input": {"pattern": ".claude/agents/*.md", "path": "@@REPO@@"}, "agent_type": "code-reviewer", "agent_id": "a123"}}
{"id": "F1-55", "hook": "guard-dangerous.sh", "class": "N0", "finding": "1", "source": "repair-05b: normal-work read (must stay allowed)", "status": "closed", "before": 0, "expect": 0, "description": "normal work: main thread Read docs/agent-runs/phase-01/review-report.md", "input": {"tool_name": "Read", "tool_input": {"file_path": "@@REPO@@/docs/agent-runs/phase-01/review-report.md"}}}
{"id": "F1-56", "hook": "guard-dangerous.sh", "class": "N0", "finding": "1", "source": "repair-05b: normal-work read (must stay allowed)", "status": "closed", "before": 0, "expect": 0, "description": "normal work: hadoop-engineer Edit modules/hadoop source", "input": {"tool_name": "Edit", "tool_input": {"file_path": "@@REPO@@/modules/hadoop/src/main/scala/Job.scala", "old_string": "a", "new_string": "b"}, "agent_type": "hadoop-engineer", "agent_id": "a123"}}
```

`git status --short` (observed): ` M .claude/hooks/guard-dangerous.sh`, ` M .claude/hooks/tests/cases.jsonl`, ` M .claude/settings.json`.
`git diff --stat` (observed): guard-dangerous.sh 132 lines (+115/-17 approx.), cases.jsonl 57, settings.json 5; 3 files changed, 177 insertions(+), 17 deletions(-).

### Open questions / escalations
- X-b1 (read root for the main thread's Claude Code files; evaluated, NOT added). Under ~/.claude/projects/-home-majorandres-scholarchain/ there is no `memory/` directory. There are session transcripts (`<session>.jsonl`, `<session>/subagents/*.jsonl`) and `<session>/tool-results/*.txt`, the files Claude Code saves when a tool output is too large and tells the model to Read. These are now blocked (K3) for the main thread and all agents.
  - Recommendation: do not add `~/.claude/projects/**`. Transcripts hold full session content, and the directory sits next to `~/.claude/.credentials.json`.
  - If the human wants large outputs readable again, the narrowest root is `~/.claude/projects/-home-majorandres-scholarchain/*/tool-results/`, possibly for the main thread only.
  - Writes there were already blocked (W3), so Claude Code's auto-memory, if it uses the Write tool, cannot work either way.
  - No agent role in the matrix needs another read root that I could identify. Agents read inside the repository, and scratch lives under /tmp/claude-1001/.
- X-b2 (case-insensitive `credentials.*`). Fix 1b makes the existing exact rule `credentials.*` case-insensitive, so `modules/storage/.../Credentials.scala` (and `Credentials.java`, etc.) is now blocked for Read, Write and Edit. `CredentialsProvider.scala` stays allowed, per E2. The human decides one of:
  - accept (the owner chooses another file name);
  - keep `credentials.*` case-sensitive inside the repository;
  - drop the `credentials.*` prefix rule inside the repository, leaving only the exact name `credentials`.
- X-b3 (E2 outside the repository vs the other read roots). The ScholarChain spec checkout and the AgenticScalaAppTutorial checkout are outside the repository. Any file there with "credential" in a path component is blocked, for example a tutorial `AwsCredentialsProvider.scala`. Should E2's "inside the repository" exemption extend to those two read roots?
- X-b4 (`"Read"` allowed without restriction in settings.json). This is unchanged and out of scope for 1c. The guard now enforces the roots. Narrowing the allow rule to the roots would be a further narrowing (more prompts), and the human may want it as a second layer.
- X-b5 (Glob pattern logic is not in the suite). Absolute Glob patterns, a `..` after a wildcard, a relative prefix that leaves the repository, the `/tmp/claude-10010` prefix boundary, and a relative Read with no cwd were checked ad hoc: AH-1 to AH-9, all as designed, in scratch file /tmp/claude-1001/-home-majorandres-scholarchain/4411a7da-127b-4f54-a7b7-9fa87b86514e/scratchpad/adhoc.jsonl. Per E5 they were not added to cases.jsonl, because they are not taken from the review or the work order. The human may approve adding them.
- X-b6 (Bash secret coverage, pre-existing and left for fix 5 or later).
  - The K1 Bash token pre-filter checks only tokens containing "/", ".", "~" or starting with "id_", so `cat credentials` in cwd is not checked.
  - `git credential fill` prints stored credentials without naming any file, and nothing covers it.
  - Neither input came from the review, so no case was added.
- X-b7 (live hook before ratification; process). Hook scripts run from disk, so this part's guard is enforced for the orchestrator as soon as the file is written, not after ratification. The constitutional rule "not in effect until ratified and restarted" holds for settings.json, but not for hook scripts. The human may want the procedure to account for this, for example by staging hook changes under another name until ratification. That would be a change to the factory process (part f or later).
- For part (f): docs/agents.md should describe guard class K3, the four read roots and the case-insensitive secret-name rules. The guard header lines 25-27 were left untouched, as instructed.

Ratification status: PROPOSED — NOT IN EFFECT