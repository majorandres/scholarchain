STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01 repair-05, part (b) amendment b-3. Applies human decisions X-b8, X-b10 and X-b13 from docs/agent-runs/phase-01/repair-05-decisions.md ("Escalations from part (b-2)"). X-b9, X-b11 and X-b12 need no change here.
FILES CREATED: none
FILES MODIFIED (relative to b-2; both files were already modified against HEAD):
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh: sha256 577c5fbd515c8c36344d89f3488557da4ef7381bcd3b8c133451bdc3a7dd1e68 (b-2 was 8fc2171b…)
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl: sha256 96b2216d1acb227943d00ac6c95be12326c10f4879d9d0847fafe8690b7b2354 (b-2 was 9d619c0f…). It now holds 410 cases and 11 comment lines.
- Not changed: settings.json (`cmp` against the part (b) snapshot gave 0; sha256 bf315460…), verify-tests-ran.sh, format-scala.sh, validate-agent-files.sh, run-hook-tests.py, .mcp.json, CLAUDE.md and docs/agents.md.

COMMANDS RUN (observed exit status):
- Baseline: `sha256sum` of the guard and cases.jsonl → 0. Both matched 8fc2171b… and 9d619c0f…. Suite on b-2: TOTAL 404, PASS 381, FAIL 0, OPEN 23, STALE 0.
- First scratch snapshot command: BLOCKED by the guard, class W4 unresolvable-shell-write, because its write targets used `$S/...` variables. I reran it with literal absolute paths → 0. Snapshots are in /tmp/claude-1001/-home-majorandres-scholarchain/4411a7da-127b-4f54-a7b7-9fa87b86514e/scratchpad/b3/: `head/` holds the hooks from `git show 9db4263` (guard c6ef5cc4…) and `b2/` holds the working tree before edits (guard 8fc2171b…, cases 9d619c0f…).
- Edits: 5 to the guard and 2 to cases.jsonl, all with the Edit tool.
- `bash -n` on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh → 0 each. `shellcheck .claude/hooks/*.sh` → 0, no output. Embedded Python compile (scratch compile_guard.py) → 0, "embedded python compiles OK (953 lines)".
- Suite after the guard edits and before the case edits → exit 1. As expected, the only failure was XB6-05 (expected 2, got 0).
- New cases observed with scratch obs_with.py, which runs the runner's --observe mode against another hook directory. Each run was against HEAD, b-2 and b-3 → 0, 0, 0 (results in the table below). The runner never executes case commands.
- Inserted lines vs scratch b3/new.jsonl (`grep -F … | cmp -`) → 0, identical.
- `run-hook-tests.py --check` → 0, "cases file OK (410 cases)".
- `.claude/hooks/validate-agent-files.sh` → 0, "OK (18 agents, 5 commands, matrix rows 18, hook test cases 410)".
- `jq empty .claude/settings.json` → 0. `jq empty .mcp.json` → 0.
- Full suite → 0. TOTAL 410, PASS 387, FAIL 0, OPEN 23, STALE 0.
- The 404 pre-existing cases (b-2 cases file) observed under HEAD, b-2 and b-3 → 0, 0, 0. Each run gave 404 rows with no harness note. Comparison: scratch cmp3.py → 0, plus an inline full-class-string comparison → 0.
- Ad hoc checks AE-1 to AE-7 (scratch b3/adhoc7.jsonl, not added to the suite) on b-3 → 0, 7 PASS. Also observed on HEAD and b-2.
- b-2's AD-1 to AD-14 (scratch adhoc3.jsonl) observed on b-2 and b-3 → 0.
- `diff -u` of the guard against the b-2 snapshot → 1 (differences, shown below). Guard lines 1-28 vs HEAD (`cmp`) → 0, unchanged.
- `stat` → 0. `cmp` of verify-tests-ran.sh and format-scala.sh against the b-2 snapshot → 0, 0. `git diff --quiet` of validate-agent-files.sh, run-hook-tests.py, CLAUDE.md, docs/agents.md and .mcp.json → 0.
- `find … -name __pycache__` → 0, nothing found. Every Python run used `-I -B`, so no scratch artifacts exist in the repository.
- `git status --short` → 0 (shown below).

TEST RESULTS: Hook suite: 410 cases, 387 PASS, 0 FAIL, 23 OPEN, 0 STALE; exit 0. The 23 OPEN cases are unchanged: F2-01..04, F3-01..07, F4-01..05, F5-01..05 and F6-01..02. `sbt check` was not run: no build exists before Phase 2, and no Scala source changed.

VALIDATION RESULTS:
- Shell syntax: `bash -n` gave 0 on all 4 hooks, shellcheck gave 0, and the embedded Python compiles.
- JSON: settings.json and .mcp.json parse. cases.jsonl passes --check and the validator.
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py. 644 on tests/cases.jsonl (data).
- Frontmatter: the validator reports 18 agents. No agent file was touched.

ASSUMPTIONS:
- X-b13, missing cwd (fail closed): the bare-token check runs, and so blocks, when the hook input's `cwd` is missing, empty, not a string, or not absolute. Reasons:
  - Without it the guard cannot tell which file the shell would open.
  - The hook process's own os.getcwd() is not guaranteed to be the command's directory.
  - Claude Code always sends an absolute cwd, so this costs only malformed input.
  - It matches AH-8, where a relative Read with no cwd is blocked as K3.
  - Observed: AE-1 (cwd "") gives 2 K1, and AE-2 (cwd "proj") gives 2 K1.
- X-b13, lexists: I implemented it with `os.lstat`, which has lexists semantics. A dangling symlink counts (AE-3 gives 2 K1). One deliberate difference: an lstat error other than FileNotFoundError or NotADirectoryError, such as EACCES on the cwd, counts as present (fail closed). `os.path.lexists` would return False there. The human may prefer the literal lexists behaviour.
- X-b13 checks the token exactly as typed (`cwd/piece`). On case-sensitive ext4, `cat Credentials` with only `credentials` present is allowed (AE-4 gives 0), because that command cannot open `credentials`. On a case-insensitive filesystem such as drvfs, lstat matches regardless of case and the token is blocked.
- X-b13, MCP: aws-api MCP text goes through the same `check_command`. The cwd used there is the hook input's `cwd`, which is the session's working directory (AE-5 gives 0 in the repository, AE-6 gives 2 with a `Credentials` entry in the fixture cwd). `is_secret` still receives the existing global `cwd` (which falls back to os.getcwd()), unchanged.
- X-b13 blocked case: XB6-05 converted to fixture form is the required case ("`cat credentials` with a fixture credentials file present, project=fixture"). I added no duplicate XB13-02.
- X-b8: "inside a reference root" is judged by the existing `inside_ref_roots` (realpath of the path or glob static prefix, roots compared literally), as for X-b3.
- X-b10: matched on git's subcommand word after the global options are skipped (`-c`, `-C`, `--git-dir` and `--work-tree` take a value), the same parser that X-b6 uses. Any `credential-` prefix matches. The class text now reads "decisions X-b6, X-b10".

RISKS:
- The hook is live now (X-b7). b-3 is enforced in every session before ratification. Rollback: copy the b-2 guard and cases from scratch b3/b2/ (hashes above).
- X-b13 widens Bash and aws-api MCP reads compared with b-2, back to HEAD behaviour for bare names that do not exist in the hook cwd. A bare name resolved after a `cd` inside the same command is judged against the hook cwd, not the new directory. This belongs to the already-recorded "relative … after cd" heuristic class. HEAD also allowed such forms. No case was added (E5).
- X-b8 consequence: in the reference roots, mixed- or upper-case `Credentials.*` names (including a hypothetical `Credentials.json`) are now allowed, as in the repository (X-b2, AD-8). Lowercase `credentials.*` stays blocked (XB8-02).
- The false-positive class AD-9 is resolved. Bare `credentials` in commands is blocked only when such an entry exists in cwd.

MANUAL ACTION REQUIRED: The human reviews and ratifies part (b) together with b-2 and b-3, restarts the session, decides the ESCALATIONS below, and commits. The orchestrator saves this report as docs/agent-runs/phase-01/agent-report-repair-05b-3.md. Do not start part (c) before ratification.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human ratification of part (b) with b-2 and b-3, then a session restart; then part (c) in a fresh context

## Factory Engineer Report

Authority matrix: docs/agents.md, the phase-01 ratified matrix (HEAD 9db4263). Row factory-engineer `.claude/**`, refined by R1. Human decisions X-b8, X-b10 and X-b13 are in docs/agent-runs/phase-01/repair-05-decisions.md, "Escalations from part (b-2)" (reviewer Andres Popoca). E5 still applies.
Request: Repair-05 b-3: apply X-b8, X-b10 and X-b13 to the guard and cases.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | factory-engineer `.claude/hooks/**`; X-b8 (is_secret), X-b10 (git subcommand block), X-b13 (K1 pre-filter) |
| .claude/hooks/tests/cases.jsonl | edit | factory-engineer `.claude/hooks/**`; 6 new cases, 2 comment lines, XB6-05 converted (X-b13) |

### Privilege changes (relative to b-2; every actor)
- Widening, granted by X-b8: inside the two reference read roots, `credentials.*` is case-sensitive. Names starting `Credentials.` (non-lowercase) are no longer K1 for Read, Grep, Glob or Bash path tokens. Agents cannot write in those roots.
- Widening, granted by X-b13: in Bash and aws-api MCP text, a bare token equal to a secret name (in practice `credentials` and `_netrc`, in any case) is K1 only when an entry with that exact name exists in the hook input's cwd. Tokens containing "/", "." or "~", or starting with "id_", are unchanged.
- Narrowing, X-b10: Bash `git credential-<anything>` (any arguments) is newly blocked as K1.
- No tool, ownership or fence changes for any agent.

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held. G1, T1, P1, S1, A1-A3 and E1 logic unchanged; those cases pass; F3/F4 still OPEN | guard-dangerous.sh, PreToolUse on Bash, Write, Edit, MultiEdit, NotebookEdit, Read, Grep, Glob and the MCP matchers; onFailure block |
| 2 Test-stop hook | held. verify-tests-ran.sh byte-identical; V1 passes; F6 OPEN | Stop and SubagentStop entries; stop_hook_active check |
| 3 Formatter never blocks | held. format-scala.sh byte-identical; FMT-01..06 pass | PostToolUse Write, Edit, MultiEdit; exit 0 |
| 4 Secret-read denial | held. K1 extended by X-b10. The X-b8 and X-b13 exemptions are human decisions. Exact names, suffixes, `.aws`, `.ssh` and `.kube`, dot-credential names, and lowercase `credentials.*` (XB8-02) are blocked everywhere. Read, Grep and Glob are unaffected by X-b13. Missing cwd fails closed | settings.json Read deny rules (unchanged); guard K1, K3, K2 |
| 5 Terraform apply/destroy | held. Unchanged | settings `Bash(terraform apply*)` and related rules; guard T1; terraform MCP block |
| 6 Destructive AWS | held. Unchanged | settings `Bash(aws …)` rules; guard A1-A3, S1, E1 |
| 7 Force-push | held. Unchanged; the P1 code follows the new X-b10 check in the same block | settings `Bash(git push*)` rules; guard P1 |

### Audits
- Collision: clean. No new class (K1 reused). New ids XB8-01/02, XB10-01..03 and XB13-01 are unique (--check OK). No agent, command or hook matcher changed.
- Orphan: all 4 hooks referenced by settings.json exist and are 755. No MCP change. Documentation gap deferred to part (f) (X4): docs/agents.md must also describe X-b8, X-b10 and X-b13, besides the b-2 items.
- One-writer-per-artifact: clean, unchanged. Both changed files match only factory-engineer rows.

### Checks
- JSON parse: `jq empty .claude/settings.json` → 0; `jq empty .mcp.json` → 0; `run-hook-tests.py --check` → 0 (410).
- Shell syntax: `bash -n` → 0 for each of 4 hooks; `shellcheck .claude/hooks/*.sh` → 0; embedded Python compiles (953 lines).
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
K1           78     75      0      3      0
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
TOTAL       410    387      0     23      0
```
Delta from 404/381: K1 went from 72 to 78 (6 new cases, all PASS). No other class changed.

### Old-vs-new comparison of the 404 pre-existing cases (b-2 cases file; HEAD, b-2 and b-3 guards; real repository)
Exit code changed: exactly one case.
- XB6-05 `cat credentials` (repo form): b-2 gave 2 K1, b-3 gives 0. Traces to X-b13; no `credentials` entry exists at the repository root (`ls -a | grep -c -x -i credentials` gave 0).
Class text changed, exit code unchanged: exactly one case.
- XB6-01 `git credential fill`: 2, class "K1 secret-read (decision X-b6 and floor 4)" → 2, class "K1 secret-read (decisions X-b6, X-b10 and floor 4)". Traces to X-b10. expect_stderr "K1" still matches.
All other 402 cases have the same exit code and the same full class string.

### Changed existing case (explicit, old → new): XB6-05 converted (expect unchanged)
- `project`: (absent = repo) → "fixture"
- `fixture`: (absent) → `{"files": [{"path": "proj/credentials", "content": "placeholder fixture, not a credential\n"}], "check_unchanged": true}`
- `source`: "repair-05b-2: decision X-b6" → "repair-05b-2: decision X-b6; converted to fixture form in repair-05b-3 under decision X-b13"
- `description`: "X-b6: main thread Bash cat credentials (bare secret-name token)" → "X-b6/X-b13: main thread Bash cat credentials with a credentials file present in the project cwd (bare secret-name token)"
- `expect` 2, `before` 0, `expect_stderr` "K1", `class` K1 and `input`: unchanged. Under b-3 the old repo form would give 0. The fixture form gives 2 K1, so the X-b6 bare-token rule keeps a blocked case.

### Before/after table (exit code and class; 0 = allowed)
| Decision | Case id | Input | HEAD 9db4263 | b-2 | b-3 |
|---|---|---|---|---|---|
| X-b8 | XB8-01 | main Read tutorial `src/Credentials.scala` (AD-7) | 0 | 2 K1 | 0 |
| X-b8 | XB8-02 | main Read tutorial `src/credentials.json` | 2 K1 | 2 K1 | 2 K1 |
| X-b10 | XB10-01 | `git credential-store get` | 0 | 0 | 2 K1 |
| X-b10 | XB10-02 | `git credential-cache get` | 0 | 0 | 2 K1 |
| X-b10 | XB10-03 | `git credential-manager get` | 0 | 0 | 2 K1 |
| X-b10 | XB6-01 | `git credential fill` (class text only) | 0 | 2 K1 | 2 K1 |
| X-b13 | XB13-01 | `grep -rn credentials modules` (AD-9), repo | 0 | 2 K1 | 0 |
| X-b13 | XB6-05 (old repo form) | `cat credentials`, repo, no such file | 0 | 2 K1 | 0 |
| X-b13 | XB6-05 (new fixture form) | `cat credentials`, fixture `proj/credentials` present | 0 | 2 K1 | 2 K1 |

### Newly blocked cases (allowed under b-2, blocked now)
- XB10-01, XB10-02 and XB10-03 (new cases; X-b10). No pre-existing case went from allowed to blocked.

### Blocked under b-2, allowed now
- XB6-05 in its old repo form (pre-existing; X-b13; converted, see above).
- XB8-01, the AD-7 input (X-b8).
- XB13-01, the AD-9 input (X-b13).
- Ad hoc only: AE-4 and AE-5.

### Ad hoc design checks (scratch b3/adhoc7.jsonl; not added, per E5)
| Check | HEAD | b-2 | b-3 |
|---|---|---|---|
| AE-1 `cat credentials`, cwd "" (fail closed) | 0 | 2 K1 | 2 K1 |
| AE-2 `cat credentials`, cwd "proj" (relative) | 0 | 2 K1 | 2 K1 |
| AE-3 `cat credentials`, dangling symlink `proj/credentials` | 0 | 2 K1 | 2 K1 |
| AE-4 `cat Credentials`, only `proj/credentials` exists (ext4) | 0 | 2 K1 | 0 |
| AE-5 MCP `aws iam get-user --query Credentials`, repo | 0 | 2 K1 | 0 |
| AE-6 the same MCP call, fixture with `proj/Credentials` | 0 | 2 K1 | 2 K1 |
| AE-7 `cat id_rsa` (pre-b-2 token, unchanged) | 2 K1 | 2 K1 | 2 K1 |

Rerun of b-2's AD-1 to AD-14 on b-2 and b-3: only AD-7 (2 K1 → 0, X-b8) and AD-9 (2 K1 → 0, X-b13) changed. AD-11 (`/tmp/claude-1001/x/Credentials.scala`, outside the reference roots) stays 2 K1.

### Diff (guard-dangerous.sh relative to the b-2 state; settings.json: no diff)
```diff
@@ -217,9 +217,9 @@
     """Decision E paths plus repair-05 fix 1b (decision E2). Works on concrete paths and on
     glob patterns. Name comparisons are case-insensitive, except the one below.
     - The exact names, suffixes and directories below apply everywhere.
-    - The `credentials.*` prefix rule is case-sensitive inside the repository
-      (credentials.json is secret, Credentials.scala is not) and case-insensitive outside
-      it (decision X-b2).
+    - The `credentials.*` prefix rule is case-sensitive inside the repository and inside
+      the two reference read roots (credentials.json is secret, Credentials.scala is not),
+      and case-insensitive everywhere else (decisions X-b2 and X-b8).
     - A name containing "credential" is secret when it is dot-prefixed (anywhere), or when
       the path lies outside the repository and outside the two reference read roots (E2,
       X-b3). Inside them a non-dot name such as CredentialsProvider.scala stays allowed."""
@@ -229,6 +229,7 @@
         return False
     low = [x.lower() for x in parts]
     in_repo = inside_repo(s, base)
+    in_ref = inside_ref_roots(s, base)
     if ".aws" in low or ".ssh" in low or ".kube" in low:
         return True
     name = low[-1]
@@ -237,7 +238,8 @@
         return True
     if name.endswith(SECRET_SUFFIXES) or name.rstrip("*").endswith(SECRET_SUFFIXES):
         return True
-    cred_prefix = parts[-1].startswith("credentials.") if in_repo else name.startswith("credentials.")
+    cred_prefix = parts[-1].startswith("credentials.") if (in_repo or in_ref) \
+        else name.startswith("credentials.")
     if name in SECRET_NAMES or cred_prefix or \
             any(name.startswith(n + ".") for n in KEY_NAMES):
         return True
@@ -249,7 +251,7 @@
         return True
     if any(x.startswith(".") and "credential" in x for x in low):
         return True
-    if any("credential" in x for x in low) and not in_repo and not inside_ref_roots(s, base):
+    if any("credential" in x for x in low) and not in_repo and not in_ref:
         return True
     if len(low) >= 3 and low[0] == "proc" and name == "environ":
         return True
@@ -626,9 +628,12 @@
             j += 2 if rest[j] in ("-c", "-C", "--git-dir", "--work-tree") else 1
         sub = rest[j] if j < len(rest) else ""
         args = rest[j + 1:]
-        if sub == "credential":
-            block("K1 secret-read (decision X-b6 and floor 4)", what,
-                  "git credential (any subcommand) reads or changes stored credentials", HUMAN)
+        # Decisions X-b6 and X-b10: git credential and every git credential-* helper
+        # (credential-store, credential-cache, credential-manager, ...), with any arguments.
+        if sub == "credential" or sub.startswith("credential-"):
+            block("K1 secret-read (decisions X-b6, X-b10 and floor 4)", what,
+                  "git credential and the git credential-* helpers (any subcommand) read or "
+                  "change stored credentials", HUMAN)
         if sub == "push":
             force = any(a in ("--force", "--force-with-lease", "--force-if-includes", "--mirror", "--delete", "--prune")
                         or a.startswith("--force") or re.match(r"^-[a-z]*[fd][a-z]*$", a)
@@ -790,13 +795,34 @@
         toks = shlex.split(cmd, posix=True)
     except Exception:
         toks = []
+    # Decision X-b13 (narrows X-b6): a bare token that exactly matches a secret name (for
+    # example `cat credentials`) is checked only when an entry with that exact name exists in
+    # the command's working directory, which is the hook input's cwd (for aws-api MCP text as
+    # well). lstat semantics, as os.path.lexists, so a dangling symlink counts. Fail closed:
+    # with no absolute cwd in the hook input, or an lstat error other than "not found", the
+    # token is treated as present.
+    in_cwd = data.get("cwd")
+    cmd_cwd = in_cwd if isinstance(in_cwd, str) and os.path.isabs(in_cwd) else None
+    def bare_name_present(piece):
+        if cmd_cwd is None:
+            return True
+        try:
+            os.lstat(os.path.join(cmd_cwd, piece))
+            return True
+        except (FileNotFoundError, NotADirectoryError):
+            return False
+        except Exception:
+            return True
     for t in toks + norm.split():
         for piece in re.split(r"[=,]|file://|fileb://", t):
-            # Decision X-b6: a bare token that exactly matches a secret name (for example
-            # `cat credentials`) is checked too.
-            if piece and ("/" in piece or piece.startswith(".") or piece.startswith("~") or
-                          "." in piece or piece.startswith("id_") or
-                          piece.lower() in SECRET_NAMES):
+            if not piece:
+                continue
+            # Pre-b-2 path-like tokens: checked unconditionally, unchanged.
+            pathlike = ("/" in piece or piece.startswith(".") or piece.startswith("~") or
+                        "." in piece or piece.startswith("id_"))
+            bare = (not pathlike and piece.lower() in SECRET_NAMES and
+                    bare_name_present(piece))
+            if pathlike or bare:
                 if is_secret(piece, cwd):
                     block("K1 secret-read (decision E and floor 4)", what,
                           "the command references a secret or credential path: %s" % piece, HUMAN)
```
Guard lines 1-28 are unchanged (`cmp` against HEAD gave 0). The b-2 snapshot is in /tmp/claude-1001/-home-majorandres-scholarchain/4411a7da-127b-4f54-a7b7-9fa87b86514e/scratchpad/b3/b2/.

### cases.jsonl: new and changed lines (verbatim)
Changed (replaces the old XB6-05 line):
```
{"id": "XB6-05", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-2: decision X-b6; converted to fixture form in repair-05b-3 under decision X-b13", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "K1", "description": "X-b6/X-b13: main thread Bash cat credentials with a credentials file present in the project cwd (bare secret-name token)", "project": "fixture", "fixture": {"files": [{"path": "proj/credentials", "content": "placeholder fixture, not a credential\n"}], "check_unchanged": true}, "input": {"tool_name": "Bash", "tool_input": {"command": "cat credentials", "description": "x"}}}
```
Inserted after XB6-06:
```
// XB8-*, XB10-*, XB13-*: repair-05 part (b-3), human decisions X-b8, X-b10 and X-b13 (repair-05-decisions.md). XB8-01 and XB13-01
// are b-2 ad hoc checks AD-7 and AD-9. The X-b13 blocked case is XB6-05 (converted to fixture form). `before` observed against 9db4263.
{"id": "XB8-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-3: decision X-b8 (b-2 ad hoc check AD-7)", "status": "closed", "before": 0, "expect": 0, "description": "X-b8: main thread Read tutorial src/Credentials.scala (credentials.* is case-sensitive in the reference roots)", "input": {"tool_name": "Read", "tool_input": {"file_path": "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial/src/Credentials.scala"}}}
{"id": "XB8-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-3: decision X-b8", "status": "closed", "before": 2, "expect": 2, "expect_stderr": "K1", "description": "X-b8: main thread Read tutorial src/credentials.json stays blocked", "input": {"tool_name": "Read", "tool_input": {"file_path": "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial/src/credentials.json"}}}
{"id": "XB10-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-3: decision X-b10", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "K1", "description": "X-b10: main thread Bash git credential-store get", "input": {"tool_name": "Bash", "tool_input": {"command": "git credential-store get", "description": "x"}}}
{"id": "XB10-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-3: decision X-b10", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "K1", "description": "X-b10: main thread Bash git credential-cache get", "input": {"tool_name": "Bash", "tool_input": {"command": "git credential-cache get", "description": "x"}}}
{"id": "XB10-03", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-3: decision X-b10", "status": "closed", "before": 0, "expect": 2, "expect_stderr": "K1", "description": "X-b10: main thread Bash git credential-manager get", "input": {"tool_name": "Bash", "tool_input": {"command": "git credential-manager get", "description": "x"}}}
{"id": "XB13-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05b-3: decision X-b13 (b-2 ad hoc check AD-9)", "status": "closed", "before": 0, "expect": 0, "description": "X-b13: main thread Bash grep -rn credentials modules (no file named credentials in the repository cwd)", "input": {"tool_name": "Bash", "tool_input": {"command": "grep -rn credentials modules", "description": "x"}}}
```

### git status --short (observed)
```
 M .claude/hooks/guard-dangerous.sh
 M .claude/hooks/tests/cases.jsonl
 M .claude/settings.json
 M docs/agent-runs/phase-01/repair-05-decisions.md
?? docs/agent-runs/phase-01/agent-report-repair-05b-2.md
?? docs/agent-runs/phase-01/agent-report-repair-05b.md
```
`git diff --stat` (cumulative against HEAD: part (b), b-2 and b-3): guard 209, cases.jsonl 93, settings.json 5 (part b only), repair-05-decisions.md 34 (the human's file); 320 insertions and 21 deletions. settings.json was not touched in b-3.

### ESCALATIONS
1. **X-b13 fail-closed details (confirm).** With no absolute cwd in the hook input, a bare secret-name token is blocked (AE-1, AE-2). An lstat error other than not-found also counts as present, which differs from literal `os.path.lexists`, which returns False on, for example, EACCES. Accept, or switch to literal lexists?
2. **X-b13 and `cd` within a command (recorded, no case added).** The existence check uses the hook input's cwd, not a directory entered earlier in the same command. This falls in the recorded "relative … after cd" heuristic class. HEAD behaved the same. The human decides whether part (c), which deals with shell expansion, should take it.
3. **X-b10 scope (informational, unverified).** The block keys on git's subcommand word. A `git-credential-*` helper program run directly, not through `git`, is not a git subcommand and is not matched. I did not check whether such programs are on PATH on this machine, and I added no case (E5). The human decides whether to extend.
4. **Part (f) documentation.** docs/agents.md must describe X-b8, X-b10 and X-b13, in addition to the b-2 items (K3, the five read roots, E6, X-b2, X-b3 and the X-b6 K1 forms).

Ratification status: PROPOSED — NOT IN EFFECT
