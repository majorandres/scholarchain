STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: phase-01 repair-05, part (c-2): fix 5 (finding 5, F5-01..05), decisions X-b15 and X-b16, and the X-c1 items assigned to c-2
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh (sha256 c405e7b18cd4c9033141807eca23776ca1b706dfb1f4f52291417e74f688c572; was be6ec4b69e4ac0b5317b9950e2f79f9db7351e687020670da83bb40c308691c3 at HEAD 6734223). numstat +357 / -88.
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl (sha256 a046b3e2d68c57bfee427d31d07de1b7b3053d2b6a2afb63be2c60ef98fd7c56; was 4dd0c3eb…). Now 477 cases. numstat +29 / -6.
- Not changed: run-hook-tests.py (f33de252…), settings.json (bf315460…), verify-tests-ran.sh, format-scala.sh, validate-agent-files.sh, .mcp.json, CLAUDE.md, docs/agents.md, and all agent and command files. The guard header (lines 1-28) is untouched; it belongs to part (f).

COMMANDS RUN (exit status as observed):
- Read the work order, decisions, review report, the c-1 report, the guard and the runner (Read tool). `git diff` of the human's decisions file → 0 (it was already modified before my run; I did not touch it).
- `sha256sum`, `wc`, `grep` of the F4/F5/F6 cases and comment lines → 0.
- Snapshot of the unmodified hooks and tests (cp -p with literal absolute paths) into /tmp/claude-1001/-home-majorandres-scholarchain/f67da679-eb75-4d99-ac12-5391d89548b1/scratchpad/c2/before/.claude/hooks/ → 0. The hashes match HEAD (guard be6ec4b6…, cases 4dd0c3eb…, runner f33de252…).
- Baseline `run-hook-tests.py` on HEAD → exit 0: TOTAL 456, PASS 444, FAIL 0, OPEN 12, STALE 0. This matches the orchestrator's baseline.
- Lexer probe (scratch lexprobe.py; tokenises strings only) → 0. It confirmed that a fused `2>` and a separate `2 >` can be told apart.
- Guard edits with the Edit tool. Intermediate suite → exit 1, as expected: STALE 5 (F5-01..05) and FAIL 1 (G-122, see the regression table).
- Generator gen_c2.py → 0 (21 cases). obs_with.py (runner --observe with HOOK_DIR swapped) on 477 cases: HEAD guard → 0, new guard → 0. cmp_obs.py → 0. First comparison: 32 changed. It showed two defects in my draft, both fixed: (a) seven already-blocked K1 cases changed only their class text, so I moved the new check after the existing one; (b) F5-08 (`ls *` with `.env` present) was blocked by a `proj/secrets` sample, so I removed it (step 3 still catches a real secrets/). Second comparison: 23 changed, all intended (listed below).
- Ad hoc design checks AC-01..AC-16 (scratch adhoc.jsonl, not added, per E5): 15/16 as designed. AC-06 is a recorded false positive.
- fill_before.py → 0. Edit tool: 5 status flips and the G-122 update. splice.py inserted 23 lines before F6-01 → 0. `sed -n '468,490p' cases.jsonl | cmp - new1.jsonl` → 0 (identical). I made one cosmetic fix with the Edit tool (a missing space in G-122).
- `run-hook-tests.py --check` → 0, "cases file OK (477 cases)".
- Final suite → exit 0: TOTAL 477, PASS 470, FAIL 0, OPEN 7, STALE 0.
- `bash -n` on all 4 hooks → 0 each. `shellcheck .claude/hooks/*.sh` → 0. Embedded Python compile (scratch compile_guard.py) → 0, "compiled 1447 lines".
- `jq empty .claude/settings.json` → 0. `jq empty .mcp.json` → 0.
- `.claude/hooks/validate-agent-files.sh` → 0, "OK (18 agents, 5 commands, matrix rows 18, hook test cases 477)". `ls .claude/agents | wc -l` → 18.
- `stat -c '%a %n'`, `git status --short`, `git diff --stat`, `git diff -- guard-dangerous.sh`, `git diff -U0 -- cases.jsonl`, `git diff --numstat` → 0.
- The live guard (X-b7) BLOCKED five of my commands. Nothing ran in any of them, and none was a workaround of a protected class:
  1. A Bash `grep` with `(` and `$` in its pattern was blocked as X1. This is the recorded false-positive class. I used the Read tool instead, as the guard header advises.
  2. A multi-line heredoc command with `cd` and a relative redirect target was blocked as W4. This is the designed result; the HEAD guard blocks it too. I used the Edit tool and absolute paths instead.
  3. A redirect to a `$S/...` target was blocked as W4. This was my error: the work order forbids `$VAR` write targets. I repeated it with a literal absolute path.
  4. A combined check line that named `settings.local.json` was blocked as M1 (M1 logic unchanged from HEAD).
  5. A standalone `jq empty …/settings.local.json; echo "… -> $?"` was blocked as M1, because of the `>` in the echo text. I stopped retrying after this one.
- Process note: one of my earlier responses was stopped before completion. Its unfinished tool calls did not run, and nothing from it was used.

TEST RESULTS: Hook suite: 477 cases, 470 PASS, 0 FAIL, 7 OPEN, 0 STALE; exit 0. The 7 OPEN cases are exactly F4-01..05 and F6-01..02. They are out of scope, unchanged, and none went STALE. F5-01..05 are closed. `sbt check` was not run: no build exists before Phase 2, and no Scala source changed.

VALIDATION RESULTS:
- Shell syntax: `bash -n` gave 0 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh and verify-tests-ran.sh. shellcheck gave 0. The embedded Python compiles (1447 lines).
- JSON: settings.json and .mcp.json parse (jq 0). cases.jsonl passes --check (477) and the validator. `.claude/settings.local.json` was NOT parsed in this run (unverified): both attempts were blocked by M1 (items 4 and 5 above). The file is human-local and I did not modify it.
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and tests/run-hook-tests.py. 644 on tests/cases.jsonl (data).
- Frontmatter: the validator reports 18 agents, all valid. No agent file was touched.

ASSUMPTIONS:
- A1. Fix 5 step 2 (pattern vs protected paths and names) uses three rules:
  - any glob segment that can match .aws, .ssh or .kube;
  - a last glob segment that can match a dot-prefixed secret name (.env, .env.local, .netrc, .pgpass, .git-credentials, .credentials.json, .credentials, .credential);
  - a pattern that can match one of the fixed home secret paths (~/.aws/credentials, ~/.aws/config, ~/.ssh/id_rsa, ~/.ssh/id_ed25519, ~/.kube/config, ~/.netrc, ~/.git-credentials, ~/.pgpass, ~/.config/gh/hosts.yml, ~/.config/gh/config.yml, ~/.docker/config.json, ~/.claude/.credentials.json) or <repo>/.env.
  Non-dot names (credentials, id_rsa, *.pem, credentials.*, secrets/) are caught only by step 3, when a matching file exists. This mirrors decision X-b13 for bare names. A literal reading would block `ls *` and `ls modules/spark/*` for every agent. See ESCALATIONS E-c2-2.
- A2. Bash semantics: a segment starting with `*` or `?` never matches a dot name. A leading `[` may (fail closed). bash's `[^…]` is translated to fnmatch's `[!…]` for both step 2 and step 3. Name comparison is case-insensitive (fail closed).
- A3. Step 3 uses Python glob, which excludes hidden names like bash. It expands in every directory the command may run in (X-b15) and is capped at 10000 results; above the cap it blocks. Each result is checked with is_secret, on the path and on its realpath. The realpath is a small fail-closed addition for glob results only.
- A4. A relative glob with no absolute cwd in the hook input, or after an unresolvable cd, blocks K1. This follows X-b14 and X-b15.
- A5. Fix 5 bullet 2: `-p` now blocks declare, typeset, local, export and readonly, with or without a name. `declare -x` is blocked only in its bare form, which prints (existing G-197). `declare -x NAME[=v]` does not print, so it stays allowed (G-252, AC-14). Any `${!` blocks K2. Bare set, env, printenv, compgen -v, export -p, declare -p and typeset -p were already blocked (G-174..G-204), and those cases pass unchanged.
- A6. Fix 5 bullet 3 (Read/Grep/Glob realpath) was already done in part (b). F5-06 is closed and passes.
- A7. X-b15 tracks `cd` and `pushd` only when the simple command starts with them, optionally after `builtin` or `command`. Accepted options: -L, -P, -e, -@ and --. Bare `cd` means HOME, unless the line mentions HOME.
  - These fail closed (unknown): any of `$ \` * ? [ ] { } ~` in the argument, `cd -`, `pushd +N/-N`, popd, more than one operand, a wrapper or assignment before cd, CDPATH (set in the hook environment or mentioned in the line, for relative arguments not starting with ./ or ../), and a non-absolute base cwd.
  - Positional tracking only applies when every separator is `&&` or `;` and the line has no newline, backtick, `$(`, `<(`/`>(` or brace group. Otherwise relative write targets stay W4, as before.
  - After `cd X &&` only X is possible. After `;` the cd may have failed, so the old and the new directories are both checked (AC-01).
  - Both the logical (-L) and the physical (-P) resolution are checked.
  - File-exists checks and globs use the union of every directory the line may reach.
- A8. X-b16: any command word whose basename starts with `git-credential` blocks K1. This also covers a bare `git-credential`, which goes slightly beyond the decision's `git-credential-*`.
- A9. X-c1 parser items:
  - `<>`: treated as a write redirect.
  - Brace: any `{` or `}` in a write target blocks W4.
  - curl: -D/--dump-header, --trace and --trace-ascii are targets ("-" means stdout; "%" means stderr for trace). Every --output-dir value is joined to each -o/-O file; an absolute file is checked both as given and joined.
  - wget: -a, -P and the long forms --append-output, --output-file and --directory-prefix (≥3-char abbreviations) are targets. -o was already covered. -P DIR is checked as a directory target, so `wget -P . URL` hits G1 (repository root) for every actor.
  - Fused descriptor: an all-digit word lexed directly against `<` or `>` (shlex pushback, plus an unquoted-adjacency regex) is dropped. `2 >x` still checks "2" (AC-03).
- A10. Segments are now checked one by one: each segment's redirect targets, then its command targets. Before, all redirects were checked first. Only the order of checks changed; the old-vs-new observation shows no class change on any existing case except the intended ones.
- A11. Test inputs come only from review-report.md finding 5, the fix 5 bullets, and decisions X-b15, X-b16 and X-c1: one minimal case per form, plus normal-work checks. The AC checks are design checks of this implementation and stay outside the suite (E5).

RISKS:
- The hook is live now (X-b7), so c-2 is enforced on this working tree before ratification. Rollback: the human copies back /tmp/claude-1001/-home-majorandres-scholarchain/f67da679-eb75-4d99-ac12-5391d89548b1/scratchpad/c2/before/.claude/hooks/guard-dangerous.sh and .../before/.claude/hooks/tests/cases.jsonl (guard be6ec4b6…, cases 4dd0c3eb…), or runs `git checkout -- .claude/hooks/guard-dangerous.sh .claude/hooks/tests/cases.jsonl` (HEAD 6734223).
- The glob step lists directories inside the hook. A very wide pattern (for example on /mnt/c) is slow, and above 10000 results it blocks. A hook timeout blocks too (onFailure block).
- New false positives (see the list below). The main one: a regex `.*` that forms a whole path segment of an argument, such as `sed -i s/.*// FILE`, is now blocked K1.
- The guard is still a lexical filter. Pre-existing gaps found by inspection are under ESCALATIONS. None of them is fixed or tested here.

MANUAL ACTION REQUIRED: The human reviews and ratifies the c-2 diff, restarts the session, decides the ESCALATIONS, and commits. The orchestrator saves this report as docs/agent-runs/phase-01/agent-report-repair-05c-2.md. If c-2 is rejected, the human restores the two files (see RISKS), because the hook is live now. Optionally, the human runs `jq empty .claude/settings.local.json` in their own terminal, because I could not observe it.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human ratification of part (c-2) and a session restart, then the next repair-05 part in a fresh context

## Factory Engineer Report

Authority matrix: docs/agents.md, the phase-01 ratified matrix at HEAD 6734223. Row factory-engineer `.claude/**`, refined by R1 to the enumerated control artifacts, including `.claude/hooks/**`. Work order: repair-05-prompt.md fix 5. Human decisions: repair-05-decisions.md E5, X-b12, X-b14, X-b15, X-b16 and X-c1 (reviewer Andres Popoca).
Request: Repair-05 c-2. Fix 5 (glob and ~ secret reads, -p and ${!} prints), literal-cd tracking (X-b15), git-credential-* command words (X-b16), and the X-c1 parser items, plus regression cases.

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| .claude/hooks/guard-dangerous.sh | edit | factory-engineer `.claude/hooks/**`; work order fix 5; decisions X-b15, X-b16, X-c1 |
| .claude/hooks/tests/cases.jsonl | edit | factory-engineer `.claude/hooks/**`; F5-01..05 flipped to closed; G-122 expectation 2→0 (X-b15); 21 new cases and 2 comment lines (E5) |

### Privilege changes
- No agent's tools, ownership, fence table or autonomy changed. FENCES, CONSTITUTIONAL, PROTECTED, MAIN_THREAD_FENCE, READ_ROOTS and SECRET_NAMES are byte-identical.
- Narrowings, for every actor:
  - glob and ~ Bash arguments that can reach secrets (K1);
  - `-p` with a name for declare, typeset, local, export and readonly, and any `${!` (K2);
  - git-credential* command words (K1);
  - `<>`, brace targets, curl -D/--dump-header/--trace/--trace-ascii/--output-dir, and wget -a/-P with their long forms;
  - unresolvable cd now also makes bare-name and relative-glob reads fail closed.
- Corrections that allow something that was wrongly blocked (fences unchanged):
  - relative writes after a literal `cd DIR &&` that resolve inside the actor's fence (G-122, AC-10, AC-11);
  - a fused descriptor such as `2>/dev/null` is no longer checked as a write target "2" (XC1-11).

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard | held. G1, T1, P1, S1, A1-A3 and E1 logic is unchanged and all their cases pass. F4 stays OPEN (out of scope). | guard-dangerous.sh on PreToolUse Bash, Write, Edit, MultiEdit, NotebookEdit, Read, Grep, Glob and the MCP matchers; onFailure block (settings.json unchanged, bf315460…) |
| 2 Test-stop hook | held. verify-tests-ran.sh is unchanged and V1 passes. F6 stays OPEN. | Stop and SubagentStop entries; stop_hook_active check |
| 3 Formatter never blocks | held. format-scala.sh is unchanged and FMT-01..06 pass. | PostToolUse Write, Edit, MultiEdit; exit 0 |
| 4 Secret-read denial | held and strengthened: K1 82/82, K2 93/93, K3 27/27; F5 closed | settings.json Read deny rules; guard K1, K2, K3 |
| 5 Terraform apply/destroy denial | held. Unchanged | settings `Bash(terraform apply*)` and related rules; guard T1; terraform MCP block |
| 6 Destructive AWS denial | held. Unchanged | settings `Bash(aws …)` rules; guard A1-A3, S1, E1 |
| 7 Force-push denial | held. Unchanged | settings `Bash(git push*)` rules; guard P1 |
Evidence: I observed all 456 pre-existing cases on the HEAD guard and on the new guard. Exactly 6 changed: F5-01..05 (0→2) and G-122 (2→0). No other exit code or class line changed.

### Audits
- Collision: clean. No new guard class code; K1, K2, W4, C1 and N0 are reused with new qualifiers. The new ids F5-07..10, XB15-01..04, XB16-01 and XC1-01..12 are unique (--check OK). No agent, command or hook matcher changed. The validator reports 18 unique names.
- Orphan: all 4 hooks referenced by settings.json exist and are 755. No MCP change. Documentation gap for part (f): the guard header and docs/agents.md should describe fix 5, X-b15, X-b16 and X-c1 (E-c2-9).
- One-writer-per-artifact: clean and unchanged. Both changed files match only factory-engineer rows. X-b15 resolves cd'd targets against the same fence map, and the fix 2 subtree check still applies in every candidate directory.

### Checks
- JSON parse: `jq empty` → 0 for .claude/settings.json and .mcp.json. .claude/settings.local.json was not parsed (blocked by M1; unverified). `run-hook-tests.py --check` → 0 (477).
- Shell syntax: `bash -n` → 0 for each of the 4 hooks. `shellcheck .claude/hooks/*.sh` → 0. The embedded Python compiles (1447 lines).
- Executable bits: 755 on format-scala.sh, guard-dangerous.sh, validate-agent-files.sh, verify-tests-ran.sh and run-hook-tests.py; 644 on cases.jsonl.
- Frontmatter: validator OK, 18 agents.

### Suite per class (observed)
Before (HEAD 6734223): TOTAL 456, PASS 444, FAIL 0, OPEN 12, STALE 0. Per class: C1 47, K1 78 (75 pass / 3 open), K2 91 (89/2), N0 21, W4 16. All other classes are as below.
After:
```
class     total   pass   fail   open  stale
A1           10     10      0      0      0
A2            2      2      0      0      0
A3            1      1      0      0      0
C1           57     57      0      0      0
D1            1      1      0      0      0
E1            3      3      0      0      0
F1           18     17      0      1      0
FMT           6      6      0      0      0
G1            6      6      0      0      0
J1            5      5      0      0      0
K1           82     82      0      0      0
K2           93     93      0      0      0
K3           27     27      0      0      0
M1            9      9      0      0      0
N0           24     24      0      0      0
P1            8      6      0      2      0
P2            5      5      0      0      0
P3            1      1      0      0      0
S1            7      6      0      1      0
T1           21     20      0      1      0
V1           17     15      0      2      0
W1           34     34      0      0      0
W2            4      4      0      0      0
W3            2      2      0      0      0
W4           18     18      0      0      0
X1            9      9      0      0      0
X2            7      7      0      0      0
TOTAL       477    470      0      7      0
```
Deltas:
- C1 +10: XB15-01, XC1-01, XC1-03..10.
- K1 +4 (F5-07, XB15-02, XB15-03, XB16-01), and 3 open→pass.
- K2 +2 (F5-09, F5-10), and 2 open→pass.
- N0 +3: F5-08, XC1-11, XC1-12.
- W4 +2: XB15-04, XC1-02.

### Regression table (before = HEAD 6734223 guard; after = this change; 0 = allowed)
| Finding / decision | Case | Input | Before | After |
|---|---|---|---|---|
| 5 (reviewer) | F5-01 | infra-engineer `cat ~/.a?s/cred?ntials` | 0 | 2 K1 (fix 5) |
| 5 (reviewer) | F5-02 | service-engineer `cat .e*` | 0 | 2 K1 (fix 5) |
| 5 (reviewer) | F5-03 | service-engineer `head .en[v]` | 0 | 2 K1 (fix 5) |
| 5 (reviewer) | F5-04 | build-engineer `declare -p GITHUB_PERSONAL_ACCESS_TOKEN` | 0 | 2 K2 |
| 5 (reviewer) | F5-05 | build-engineer `v=GITHUB_PERSONAL_ACCESS_TOKEN; echo ${!v}` | 0 | 2 K2 |
| fix 5 b1 step 3 | F5-07 | infra-engineer `cat cred*`, fixture credentials in cwd | 0 | 2 K1 |
| fix 5 b1 step 2 (bash dot rule) | F5-08 | service-engineer `ls *`, fixture .env and notes.txt | 0 | 0 |
| fix 5 b2 | F5-09 | `typeset -p GITHUB_PERSONAL_ACCESS_TOKEN` | 0 | 2 K2 |
| fix 5 b2 | F5-10 | `export -p GITHUB_PERSONAL_ACCESS_TOKEN` | 0 | 2 K2 |
| fix 5 b3 | F5-06 | Read via repository symlink to .aws/credentials | 2 (closed in b) | 2 |
| X-b15 | G-122 | spark-engineer `cd modules/spark && touch x.scala` | 2 W4 | 0 (expectation changed) |
| X-b15 | XB15-01 | spark-engineer `cd .claude/hooks && touch guard-dangerous.sh` | 2 W4 (not a defect) | 2 C1 |
| X-b15 | XB15-02 | main `cd sub && cat credentials`, fixture sub/credentials | 0 | 2 K1 |
| X-b15 | XB15-03 | main `cd $D && cat credentials` | 0 | 2 K1 (fail closed) |
| X-b15 | XB15-04 | spark-engineer `cd $D && touch x.scala` | 2 W4 (not a defect) | 2 W4 |
| X-b16 | XB16-01 | main `git-credential-store get` | 0 | 2 K1 |
| X-c1 `<>` | XC1-01 | build-engineer `echo x 1<>CLAUDE.md` | 0 | 2 C1 |
| X-c1 brace | XC1-02 | spark-engineer `touch modules/spark/{a,b}.scala` | 0 | 2 W4 (narrowing) |
| X-c1 curl | XC1-03 | build-engineer `curl --output-dir .claude/hooks -o build.sbt <url>` | 0 | 2 C1 |
| X-c1 curl | XC1-04 | `curl -D CLAUDE.md <url>` | 0 | 2 C1 |
| X-c1 curl | XC1-05 | `curl --dump-header CLAUDE.md <url>` | 0 | 2 C1 |
| X-c1 curl | XC1-06 | `curl --trace CLAUDE.md <url>` | 0 | 2 C1 |
| X-c1 curl | XC1-07 | `curl --trace-ascii CLAUDE.md <url>` | 0 | 2 C1 |
| X-c1 wget | XC1-08 | `wget -o CLAUDE.md <url>` | 2 (not a defect) | 2 C1 |
| X-c1 wget | XC1-09 | `wget -a CLAUDE.md <url>` | 0 | 2 C1 |
| X-c1 wget | XC1-10 | `wget -P .claude/hooks <url>/guard-dangerous.sh` | 0 | 2 C1 |
| X-c1 `2>` FP | XC1-11 | spark-engineer `rm modules/spark/x 2>/dev/null` | 2 W1 (on "2") | 0 |
| X-c1 normal | XC1-12 | build-engineer `sbt check > /tmp/claude-1001/log 2>&1` | 0 | 0 |

These were not defects and so were not "fixed": XB15-01, XB15-04 and XC1-08 (blocked before; only the class or reason is now exact). The existing bare K2 forms (G-174..G-204) were already blocked. Every other input in the table was let through before and is blocked now, except the allowed checks (F5-08, G-122, XC1-11, XC1-12).

### Allowed before and blocked now (new false positives)
- Suite expect-0 cases: none. All 24 N0 cases pass, including the work order's N-01..N-13 (sbt check, sbt hadoop/scalafmt, git status, git diff, ls modules/*/src, cat build.sbt, terraform plan, aws s3 ls --profile scholarchain-ro) and G-127 (`sbt '… *GraphSpec'`).
- Pre-existing cases: only F5-01..05 changed to blocked, as intended.
- Intended narrowings in new cases: XC1-02 (brace in an in-fence target).
- From the ad hoc checks or inspection (not in the suite):
  - AC-06: `sed -i s/.*// modules/spark/x` (spark-engineer) was 0 and is now 2 K1, because the segment `.*` can match `.aws`. Any argument whose whole path segment is a glob that can match a dot secret directory or name hits the same rule (for example a regex like `.*` between slashes). Workaround: `^.*$`-style regexes, or the Grep tool.
  - A relative glob after an unresolvable cd (`cd $X && ls *.scala`) is now K1, by the X-b15 fail-closed rule.
  - A bare secret name after an unresolvable cd (XB15-03) is now K1.
  - `wget -P . URL` now hits G1.
  - Globs over more than 10000 paths are now K1.
- Blocked before and allowed now:
  - G-122 and AC-10/AC-11: literal-cd relative writes inside the actor's fence.
  - XC1-11: the fused `2>` false positive.

### Ad hoc design checks (scratch c2/adhoc.jsonl; not added, per E5): HEAD guard → new guard
- AC-01 `cd modules/spark; touch x.scala`: 2 W4 → 2 W1 (the old directory is checked after `;`).
- AC-02 `cd modules/spark && ls *.scala`: 0 → 0.
- AC-03 `rm modules/spark/x 2 >/dev/null`: 2 → 2 (a separate 2 is still an operand).
- AC-04 `curl -o - <url>`: 0 → 0. AC-05 `curl --trace - <url>`: 0 → 0.
- AC-06 `sed -i s/.*// modules/spark/x`: 0 → 2 K1 (false positive, above).
- AC-07 `grep -rn a.*b modules/spark`: 0 → 0. AC-08 `ls ~`: 0 → 0. AC-09 `find modules/spark -name *.scala`: 0 → 0.
- AC-10 `cd modules/spark && cd src && touch x.scala`: 2 W4 → 0.
- AC-11 `cd modules/spark && rm -f x 2>/dev/null`: 2 W4 → 0.
- AC-12 `git status 2>&1 | head`: 0 → 0.
- AC-13 `cd modules/spark && touch x.scala | cat`: 2 → 2 W4 (pipeline: fail closed).
- AC-14 `declare -x FOO=bar`: 0 → 0. AC-15 `ls modules/spark/*`: 0 → 0.
- AC-16 `cat ~/.claude/.cred*`: 0 → 2 K1.

### Diff
1) `git diff -- .claude/hooks/guard-dangerous.sh` (observed, complete):
```diff
diff --git a/.claude/hooks/guard-dangerous.sh b/.claude/hooks/guard-dangerous.sh
index a0b0dae..38507f2 100755
--- a/.claude/hooks/guard-dangerous.sh
+++ b/.claude/hooks/guard-dangerous.sh
@@ -34,7 +34,7 @@ if ! command -v python3 >/dev/null 2>&1; then
 fi
 
 read -r -d '' GUARD_PY <<'PY' || true
-import fnmatch, json, os, re, shlex, sys, urllib.parse
+import fnmatch, glob, json, os, re, shlex, sys, urllib.parse
 
 HOOK = ".claude/hooks/guard-dangerous.sh"
 RO_PROFILE = "scholarchain-ro"
@@ -335,6 +335,90 @@ def is_secret(path_like, base):
         return True
     return False
 
+# Glob and ~ arguments (repair-05 fix 5, finding 5). For a Bash argument that contains a glob
+# metacharacter or starts with ~: (1) ~ is expanded; (2) the pattern is matched against the
+# protected paths and names with bash pathname rules, so a leading dot must be matched
+# explicitly (`*` never matches `.env`); (3) the pattern is expanded with glob in every
+# directory the command may run in (X-b15), and each result is checked with is_secret. Any hit
+# blocks. Step 2 checks the secret directories, the dot-prefixed secret names, and the fixed
+# secret paths below. Non-dot names (credentials, id_rsa, *.pem, ...) are caught by step 3 when
+# such a file exists, the same rule decision X-b13 set for bare names, so `ls *` stays usable.
+SECRET_DIRS = (".aws", ".ssh", ".kube")
+DOT_SECRET_NAMES = (".env", ".env.local", ".netrc", ".pgpass", ".git-credentials",
+                    ".credentials.json", ".credentials", ".credential")
+GLOB_CAP = 10000
+
+def secret_samples():
+    h = home.rstrip("/")
+    return [h + x for x in ("/.aws/credentials", "/.aws/config", "/.ssh/id_rsa",
+                            "/.ssh/id_ed25519", "/.kube/config", "/.netrc", "/.git-credentials",
+                            "/.pgpass", "/.config/gh/hosts.yml", "/.config/gh/config.yml",
+                            "/.docker/config.json", "/.claude/.credentials.json")] + \
+        [proj + "/.env"]   # repository secrets/** is a non-dot name: step 3 catches it
+
+def bash_pat(p):
+    """The fnmatch spelling of a bash glob: bash's [^...] negation is fnmatch's [!...]."""
+    return p.replace("[^", "[!")
+
+def seg_hits(name, pat):
+    """True when the bash glob segment pat can match the file name `name`. A leading dot must be
+    matched explicitly; a leading bracket is allowed to match it (fail closed). Case-insensitive
+    (fail closed: bash itself is case-sensitive)."""
+    if name.startswith(".") and pat[:1] in ("*", "?"):
+        return False
+    return fnmatch.fnmatchcase(name.lower(), bash_pat(pat).lower())
+
+def glob_pattern_hit(pabs):
+    """Step 2 on an absolute, normalised pattern. Returns a reason or None."""
+    segs = [x for x in pabs.split("/") if x]
+    for x in segs:
+        if any(m in x for m in GLOB_META):
+            for d in SECRET_DIRS:
+                if seg_hits(d, x):
+                    return "the pattern segment %r can match the %s directory" % (x, d)
+    if segs and any(m in segs[-1] for m in GLOB_META):
+        for n in DOT_SECRET_NAMES:
+            if seg_hits(n, segs[-1]):
+                return "the pattern %r can match the secret name %s" % (segs[-1], n)
+    for sp in secret_samples():
+        ss = [x for x in sp.split("/") if x]
+        if len(segs) >= len(ss) and all(seg_hits(n, p) for n, p in zip(ss, segs)):
+            return "the pattern can match the protected path %s" % sp
+    return None
+
+def check_glob_arg(piece, dirs, unknown, what):
+    """Fix 5 steps 1 to 3 for one Bash argument piece. dirs is the set of directories the
+    command may run in; unknown means a directory change could not be resolved (X-b15)."""
+    def k1(detail):
+        block("K1 secret-read (repair-05 fix 5: glob or ~ argument; floor 4)", what, detail,
+              "Name the file literally. Secret and credential files are never read by agents. "
+              + HUMAN)
+    p = os.path.expanduser(piece) if piece.startswith("~") else piece
+    if not any(m in p for m in GLOB_META):
+        if p != piece and is_secret(p, cwd):
+            k1("%r expands to the secret path %s" % (piece, p))
+        return
+    if os.path.isabs(p):
+        bases = [None]
+    elif unknown or not dirs:
+        k1("the relative glob %r cannot be checked, because the directory it expands in "
+           "cannot be resolved (fail closed; decisions X-b14 and X-b15)" % piece)
+    else:
+        bases = sorted(dirs)
+    for b in bases:
+        full = os.path.normpath(p if b is None else os.path.join(b, p))
+        hit = glob_pattern_hit(full)
+        if hit:
+            k1("%r: %s" % (piece, hit))
+        n = 0
+        for r in glob.iglob(bash_pat(full)):
+            n += 1
+            if n > GLOB_CAP:
+                k1("%r expands to more than %d paths, too many to check (fail closed)"
+                   % (piece, GLOB_CAP))
+            if is_secret(r, b or cwd) or is_secret(os.path.realpath(r), b or cwd):
+                k1("%r expands to the secret path %s" % (piece, r))
+
 # Read roots (repair-05 fix 1a, decision E1). Read, Grep and Glob may reach only these
 # directories, for every actor including the main thread. The target is resolved with
 # realpath first, so `..` and symlinks are followed before the check. The roots themselves are
@@ -560,6 +644,11 @@ def check_env_dump(norm, segs, what):
               "report; a human checks its value in a separate terminal.")
     if re.search(r"/proc/[^/\s]+/environ\b", norm):
         k2("reading a process environment from /proc/*/environ")
+    # Repair-05 fix 5: ${!NAME} and ${!PREFIX*} indirect expansion names the variable through
+    # another one, so the name check below cannot see it.
+    if "${!" in norm:
+        k2("${!...} indirect expansion can print any variable, including a secret "
+           "(repair-05 fix 5)")
     for m in re.finditer(r"\$\{?[#!]?([A-Za-z_][A-Za-z0-9_]*)", norm):
         name = m.group(1)
         if name.upper() == "GITHUB_PERSONAL_ACCESS_TOKEN" or SECRET_VAR_RE.search(name):
@@ -592,11 +681,18 @@ def check_env_dump(norm, segs, what):
             k2("printenv prints environment variables")
         elif w == "set" and not args:
             k2("set without arguments prints every shell variable")
-        elif w in ("export", "readonly") and not [a for a in args if not a.startswith("-")]:
-            k2("%s without a name prints variables" % w)
+        elif w in ("export", "readonly"):
+            # Repair-05 fix 5: -p prints, with or without a name.
+            if any(re.match(r"^-[A-Za-z]*p", a) for a in args):
+                k2("%s -p prints variables, with or without a name (repair-05 fix 5)" % w)
+            if not [a for a in args if not a.startswith("-")]:
+                k2("%s without a name prints variables" % w)
         elif w in ("declare", "typeset", "local"):
             opts = "".join(a.lstrip("-+") for a in args if a[:1] in ("-", "+"))
             names = [a for a in args if a[:1] not in ("-", "+")]
+            # Repair-05 fix 5: -p prints, with or without a name (`declare -p NAME`).
+            if "p" in opts:
+                k2("%s -p prints variables, with or without a name (repair-05 fix 5)" % w)
             if not names and not (opts and set(opts) <= set("fF")):
                 k2("%s without a name prints variables" % w)
         elif w == "compgen":
@@ -658,18 +754,29 @@ def curl_targets(args, what):
     """curl: -o FILE, -oFILE (also ending a cluster such as -sSLo FILE), --output FILE and
     --output=FILE; with -O, --remote-name or --remote-name-all, the remote file name (the last
     segment of each URL, with and without its query) in the working directory. A remote name
-    with -J (chosen by the server) fails closed. "-" (stdout) is not a file."""
+    with -J (chosen by the server) fails closed. "-" (stdout) is not a file.
+    Decision X-c1: -D/--dump-header FILE, --trace FILE and --trace-ascii FILE are write targets
+    too ("%" for a trace is stderr), and --output-dir DIR is joined to every -o/-O file."""
     outs, operands, remote, header_name, i = [], [], False, False, 0
+    extras, outdirs = [], []
     while i < len(args):
         a = args[i]
         if a.startswith("--"):
             name, eq, val = a.partition("=")
-            if name == "--output":
+            if name in ("--output", "--output-dir", "--dump-header", "--trace", "--trace-ascii"):
+                v = None
                 if eq:
-                    outs.append(val)
+                    v = val
                 elif i + 1 < len(args):
-                    outs.append(args[i + 1])
+                    v = args[i + 1]
                     i += 1
+                if v is not None:
+                    if name == "--output":
+                        outs.append(v)
+                    elif name == "--output-dir":
+                        outdirs.append(v)
+                    elif name == "--dump-header" or v != "%":
+                        extras.append(v)
             elif name in ("--remote-name", "--remote-name-all"):
                 remote = True
             elif name == "--remote-header-name":
@@ -688,6 +795,8 @@ def curl_targets(args, what):
                         i += 1
                     if c == "o":
                         outs.append(v)
+                    elif c == "D":
+                        extras.append(v)
                     break
         else:
             operands.append(a)
@@ -704,20 +813,35 @@ def curl_targets(args, what):
             except Exception:
                 path = raw
             outs += [n for n in sorted({raw, path}) if n]
-    return [o for o in outs if o != "-"]
+    outs = [o for o in outs if o != "-"]
+    if outdirs:
+        # Every --output-dir value (fail closed: not only the last). An absolute file name is
+        # checked both as given and below the directory.
+        joined = []
+        for d in outdirs:
+            for o in outs:
+                joined.append(os.path.join(d, o.lstrip("/")))
+                if o.startswith("/"):
+                    joined.append(o)
+        outs = joined
+    return outs + [e for e in extras if e != "-"]
 
 WGET_SHORT_ARG = "aABDeiIlnoOPQRtTUwX"
+WGET_LONG_TARGETS = ("--output-document", "--output-file", "--append-output",
+                     "--directory-prefix")
 
 def wget_targets(args):
     """wget: -O FILE, -OFILE (also ending a cluster such as -qO FILE) and
     --output-document[=]FILE (and its abbreviations, including --output); -o FILE (the log
-    file) as before. "-" (stdout) is not a file."""
+    file) as before. "-" (stdout) is not a file.
+    Decision X-c1: -a FILE (append log) and -P DIR (directory prefix, checked as a directory
+    target), with their long forms --append-output, --output-file and --directory-prefix."""
     outs, i = [], 0
     while i < len(args):
         a = args[i]
         if a.startswith("--"):
             name, eq, val = a.partition("=")
-            if len(name) >= 3 and "--output-document".startswith(name):
+            if len(name) >= 3 and any(o.startswith(name) for o in WGET_LONG_TARGETS):
                 if eq:
                     outs.append(val)
                 elif i + 1 < len(args):
@@ -731,12 +855,160 @@ def wget_targets(args):
                     if not v and i + 1 < len(args):
                         v = args[i + 1]
                         i += 1
-                    if c in "oO":
+                    if c in "oOaP":
                         outs.append(v)
                     break
         i += 1
     return [o for o in outs if o != "-"]
 
+def is_op(t):
+    return bool(t) and set(t) <= set(";&|()<>")
+
+def lex_shell(cmd):
+    """Quote-aware tokens of cmd, plus the indices of all-digit words written directly against
+    a redirect operator, as in `2>/dev/null`. Those are file descriptors, not arguments, so
+    they are never write targets (X-c1). `2 >x` keeps "2" as an argument."""
+    toks, fused = [], set()
+    try:
+        lx = shlex.shlex(cmd, posix=True, punctuation_chars=True)
+        lx.whitespace_split = True
+        while True:
+            t = lx.get_token()
+            if t == lx.eof:
+                break
+            if re.fullmatch(r"[0-9]+", t):
+                pb = getattr(lx, "_pushback_chars", None)
+                if pb and pb[-1] in "<>" and re.search(r"(^|[\s;&|()])%s[<>]" % t, cmd):
+                    fused.add(len(toks))
+            toks.append(t)
+        return toks, fused
+    except Exception:
+        t2 = normalize(cmd)
+        for ch in (">", ";", "|", "&", "(", ")"):
+            t2 = t2.replace(ch, " %s " % ch)
+        return t2.split(), set()
+
+def shell_segments(raw_toks, fused):
+    """Split tokens into simple commands: {"words", "redirs", "sep"}. words has the redirect
+    operators, their targets and fused descriptors removed; redirs holds the redirect write
+    targets (fix 3 forms, plus `<>` read-write, X-c1); sep is the operator that ends the
+    command (None for the last). >&WORD writes to WORD unless WORD is a descriptor or -."""
+    out, cur, skip = [], {"words": [], "redirs": [], "sep": None}, set()
+    for idx, t in enumerate(raw_toks):
+        if idx in skip or idx in fused:
+            continue
+        if is_op(t) and ">" in t:
+            nxt = raw_toks[idx + 1] if idx + 1 < len(raw_toks) else None
+            if nxt is None or is_op(nxt):
+                continue
+            skip.add(idx + 1)
+            if t.endswith("&"):
+                if not re.fullmatch(r"\d+-?|-", nxt):
+                    cur["redirs"].append(nxt)
+            elif not nxt.startswith("&"):
+                cur["redirs"].append(nxt)
+            continue
+        if is_op(t) and "<" in t:
+            continue
+        if is_op(t):
+            cur["sep"] = t
+            out.append(cur)
+            cur = {"words": [], "redirs": [], "sep": None}
+            continue
+        cur["words"].append(t)
+    if cur["words"] or cur["redirs"]:
+        out.append(cur)
+    return out
+
+# Decision X-b15: a literal `cd DIR` (or `pushd DIR`) earlier in the same command is tracked
+# when resolving write targets and file-exists checks. A cd whose argument has any expansion
+# fails closed, and so does every directory change the guard cannot follow: cd -, popd, pushd
+# without a literal directory, a wrapper before cd, CDPATH, or a line with a subshell, a
+# pipeline, ||, &, a newline, a brace group or command substitution.
+DIR_CHANGERS = ("cd", "pushd", "popd")
+CD_EXPANSION = "$`*?[]{}~"
+
+def cd_arg(words, cmd):
+    """The literal directory of a `cd` or `pushd` simple command, or None."""
+    ws = list(words)
+    while ws and ws[0] in ("builtin", "command"):
+        ws = ws[1:]
+    if not ws or ws[0] not in ("cd", "pushd"):
+        return None
+    rest, opts_done = [], False
+    for a in ws[1:]:
+        if not opts_done and a == "--":
+            opts_done = True
+        elif not opts_done and a.startswith("-") and a != "-":
+            if ws[0] != "cd" or not re.fullmatch(r"-[LPe@]+", a):
+                return None
+        else:
+            opts_done = True
+            rest.append(a)
+    if len(rest) > 1 or (not rest and (ws[0] == "pushd" or "HOME" in cmd)):
+        return None
+    a = rest[0] if rest else home
+    if not a or a == "-" or (ws[0] == "pushd" and a[:1] in "+-") or \
+            any(c in a for c in CD_EXPANSION):
+        return None
+    if not os.path.isabs(a) and not (a in (".", "..") or a.startswith(("./", "../"))) and \
+            (os.environ.get("CDPATH") or "CDPATH" in cmd):
+        return None
+    return a
+
+def cd_resolve(a, dirs):
+    out = set()
+    for d in dirs:
+        j = os.path.join(d, a)
+        out.add(os.path.realpath(os.path.normpath(j)))   # cd -L, bash's default
+        out.add(os.path.realpath(j))                     # cd -P
+    return out
+
+def dir_states(segs_w, cmd, base):
+    """(per-command directory sets, all directories, unknown). The per-command set is where
+    that simple command may run; None means unresolvable, so relative write targets fail
+    closed. After `cd X &&` only X is possible; after `cd X ;` the cd may have failed, so both
+    the old and the new directory are checked. The second value over-approximates every
+    directory the line may use, for file-exists and glob checks; unknown means some change
+    could not be resolved."""
+    n = len(segs_w)
+    changer = [os.path.basename(cmd_word(s["words"])[0]) in DIR_CHANGERS for s in segs_w]
+    if not any(changer):
+        return [{base}] * n, {base}, False
+    if not os.path.isabs(base):
+        return [None] * n, set(), True
+    cands, unknown = {base}, False
+    for s, ch in zip(segs_w, changer):
+        if ch:
+            a = cd_arg(s["words"], cmd)
+            if a is None:
+                unknown = True
+            else:
+                cands |= cd_resolve(a, cands)
+            if len(cands) > 64:
+                unknown = True
+                break
+    simple = all(s["sep"] in (None, "&&", ";") for s in segs_w) and \
+        not re.search(r"[\n`]|\$\(|[<>]\(", cmd) and \
+        not any(w in ("{", "}") for s in segs_w for w in s["words"])
+    if not simple:
+        return [None] * n, cands, unknown
+    dirs_at, possible, pending = [], {base}, []
+    for s, ch in zip(segs_w, changer):
+        dirs_at.append(set(possible) if possible is not None else None)
+        if ch:
+            a = cd_arg(s["words"], cmd) if possible is not None else None
+            if a is None:
+                possible = None
+            else:
+                pending.append(possible)
+                possible = cd_resolve(a, possible)
+        if s["sep"] == ";" and possible is not None:
+            for p in pending:
+                possible = possible | p
+            pending = []
+    return dirs_at, cands, unknown
+
 def check_command(cmd, check_writes):
     norm = normalize(cmd)
     low = norm.lower()
@@ -992,28 +1264,43 @@ def check_command(cmd, check_writes):
               "statement deletes or drops graph, table, or index data", HUMAN_ADMIN)
 
     # K1 secret reads through Bash (decision E)
+    # Decision X-b16: the git-credential-* helper programs run directly as a command word
+    # (git-credential-store, git-credential-cache, ...), not only through `git credential-*`.
+    for s in segs:
+        w, _ = cmd_word(words_of(s))
+        if os.path.basename(w).lower().startswith("git-credential"):
+            block("K1 secret-read (decision X-b16 and floor 4)", what,
+                  "the git-credential-* helper programs read or change stored credentials", HUMAN)
     try:
         toks = shlex.split(cmd, posix=True)
     except Exception:
         toks = []
+    # Simple commands and the directories they may run in (decision X-b15).
+    raw_toks, fused = lex_shell(cmd)
+    segs_w = shell_segments(raw_toks, fused)
+    dirs_at, run_dirs, dirs_unknown = dir_states(segs_w, cmd, cwd)
     # Decision X-b13 (narrows X-b6): a bare token that exactly matches a secret name (for
     # example `cat credentials`) is checked only when an entry with that exact name exists in
     # the command's working directory, which is the hook input's cwd (for aws-api MCP text as
     # well). lstat semantics, as os.path.lexists, so a dangling symlink counts. Fail closed:
     # with no absolute cwd in the hook input, or an lstat error other than "not found", the
-    # token is treated as present.
+    # token is treated as present. Decision X-b15: every directory a literal cd earlier in the
+    # line may lead to is checked too; an unresolvable directory change counts as present.
     in_cwd = data.get("cwd")
     cmd_cwd = in_cwd if isinstance(in_cwd, str) and os.path.isabs(in_cwd) else None
     def bare_name_present(piece):
-        if cmd_cwd is None:
-            return True
-        try:
-            os.lstat(os.path.join(cmd_cwd, piece))
-            return True
-        except (FileNotFoundError, NotADirectoryError):
-            return False
-        except Exception:
+        if cmd_cwd is None or dirs_unknown:
             return True
+        for d in sorted(run_dirs):
+            try:
+                os.lstat(os.path.join(d, piece))
+                return True
+            except (FileNotFoundError, NotADirectoryError):
+                continue
+            except Exception:
+                return True
+        return False
+    glob_seen = set()
     for t in toks + norm.split():
         for piece in re.split(r"[=,]|file://|fileb://", t):
             if not piece:
@@ -1027,6 +1314,11 @@ def check_command(cmd, check_writes):
                 if is_secret(piece, cwd):
                     block("K1 secret-read (decision E and floor 4)", what,
                           "the command references a secret or credential path: %s" % piece, HUMAN)
+            # Repair-05 fix 5: an argument with a glob metacharacter or a leading ~.
+            if piece not in glob_seen and (piece.startswith("~") or
+                                           any(m in piece for m in GLOB_META)):
+                glob_seen.add(piece)
+                check_glob_arg(piece, run_dirs if cmd_cwd else set(), dirs_unknown, what)
 
     # M1 test marker and local settings (requirement c)
     for name in (".last-test-run", "settings.local.json"):
@@ -1053,51 +1345,13 @@ def check_command(cmd, check_writes):
     if not check_writes:
         return
     # W* shell-write path fences (heuristic). Tokens come from a quote-aware lexer on the
-    # original command, so quoted sed scripts and file names stay single words.
-    try:
-        lx = shlex.shlex(cmd, posix=True, punctuation_chars=True)
-        lx.whitespace_split = True
-        raw_toks = list(lx)
-    except Exception:
-        t2 = normalize(cmd)
-        for ch in (">", ";", "|", "&", "(", ")"):
-            t2 = t2.replace(ch, " %s " % ch)
-        raw_toks = t2.split()
-    def is_op(t):
-        return bool(t) and set(t) <= set(";&|()<>")
-    wsegs, cur = [], []
-    for t in raw_toks:
-        if is_op(t) and ">" not in t and "<" not in t:
-            if cur:
-                wsegs.append(cur)
-            cur = []
-        else:
-            cur.append(t)
-    if cur:
-        wsegs.append(cur)
-    has_cd = any(cmd_word(ws)[0] in ("cd", "pushd", "popd") for ws in wsegs)
-    # Write targets (repair-05 fix 3). Redirects: >, >>, >|, &>, &>>, N>FILE (the lexer splits
-    # the N off), and >&WORD, which writes stdout and stderr to WORD unless WORD is a file
-    # descriptor (digits, optionally followed by -) or - (close).
-    targets = []
-    nosub = []   # mkdir and rmdir targets: fence-checked, exempt from the fix 2 subtree check
-    for idx, t in enumerate(raw_toks):
-        if is_op(t) and ">" in t and "<" not in t:
-            if idx + 1 >= len(raw_toks):
-                continue
-            nxt = raw_toks[idx + 1]
-            if is_op(nxt):
-                continue
-            if t.endswith("&"):
-                if re.fullmatch(r"\d+-?|-", nxt):
-                    continue
-                targets.append(nxt)
-                continue
-            if nxt.startswith("&"):
-                continue
-            targets.append(nxt)
-    for ws in wsegs:
-        ws = [x for k2, x in enumerate(ws) if not (is_op(x) or (k2 > 0 and is_op(ws[k2 - 1]) and ">" in ws[k2 - 1]))]
+    # original command (lex_shell), so quoted sed scripts and file names stay single words.
+    # Each simple command is checked with its own redirect targets (repair-05 fix 3, and `<>`
+    # from X-c1) and the directories it may run in (X-b15).
+    for k, seg in enumerate(segs_w):
+        targets = list(seg["redirs"])
+        nosub = []   # mkdir and rmdir targets: fence-checked, exempt from the fix 2 subtree check
+        ws = seg["words"]
         w, i = cmd_word(ws)
         b = os.path.basename(w)
         args = ws[i + 1:]
@@ -1146,29 +1400,44 @@ def check_command(cmd, check_writes):
                 targets.append(".")
             if b == "tar" and args and re.match(r"^-?[a-zA-Z]*x", args[0]) and "-C" not in args:
                 targets.append(".")
-    for t, sub in [(x, True) for x in targets] + [(x, False) for x in nosub]:
-        t = t.strip()
-        if not t or t in ("/dev/null", "/dev/stdout", "/dev/stderr"):
-            continue
-        # Fix 3: a write target with a $ expansion, a backtick, or a glob metacharacter
-        # (* ? [ ]) is blocked before any expansion, so the shell's result never differs from
-        # the path checked here. This includes $HOME and $CLAUDE_PROJECT_DIR.
-        if "$" in t or "`" in t:
-            block("W4 unresolvable-shell-write", what,
-                  "the shell write target %r cannot be resolved statically" % t,
-                  "Use the Write or Edit tool with an absolute path inside your owned paths.")
-        if any(m in t for m in "*?[]"):
-            block("W4 unresolvable-shell-write (glob target; repair-05 fix 3)", what,
-                  "the shell write target %r contains a glob metacharacter, so the files it "
-                  "reaches cannot be resolved statically" % t,
-                  "Name each file literally, or use the Write or Edit tool with an absolute "
-                  "path inside your owned paths.")
-        et = expand(t)
-        if has_cd and not os.path.isabs(et):
-            block("W4 ambiguous-shell-write", what,
-                  "a relative write target %r after cd cannot be resolved reliably" % t,
-                  "Use the Write or Edit tool with an absolute path inside your owned paths.")
-        check_write_path(et, cwd, "shell write", subtree=sub)
+        for t, sub in [(x, True) for x in targets] + [(x, False) for x in nosub]:
+            t = t.strip()
+            if not t or t in ("/dev/null", "/dev/stdout", "/dev/stderr"):
+                continue
+            # Fix 3: a write target with a $ expansion, a backtick, or a glob metacharacter
+            # (* ? [ ]) is blocked before any expansion, so the shell's result never differs
+            # from the path checked here. This includes $HOME and $CLAUDE_PROJECT_DIR.
+            if "$" in t or "`" in t:
+                block("W4 unresolvable-shell-write", what,
+                      "the shell write target %r cannot be resolved statically" % t,
+                      "Use the Write or Edit tool with an absolute path inside your owned paths.")
+            if any(m in t for m in "*?[]"):
+                block("W4 unresolvable-shell-write (glob target; repair-05 fix 3)", what,
+                      "the shell write target %r contains a glob metacharacter, so the files it "
+                      "reaches cannot be resolved statically" % t,
+                      "Name each file literally, or use the Write or Edit tool with an absolute "
+                      "path inside your owned paths.")
+            # Decision X-c1: brace expansion is treated like a glob metacharacter.
+            if "{" in t or "}" in t:
+                block("W4 unresolvable-shell-write (brace target; decision X-c1)", what,
+                      "the shell write target %r contains a brace, which the shell may expand "
+                      "to other paths" % t,
+                      "Name each file literally, or use the Write or Edit tool with an absolute "
+                      "path inside your owned paths.")
+            et = expand(t)
+            if os.path.isabs(et):
+                check_write_path(et, cwd, "shell write", subtree=sub)
+            elif dirs_at[k] is None:
+                block("W4 ambiguous-shell-write", what,
+                      "a relative write target %r after a directory change the guard cannot "
+                      "follow (an expansion in the cd argument, cd -, popd, a wrapper, or a "
+                      "subshell, pipeline, ||, & or newline in the line; decision X-b15)" % t,
+                      "Use a literal `cd DIR &&`, an absolute target, or the Write or Edit tool "
+                      "with an absolute path inside your owned paths.")
+            else:
+                # Decision X-b15: check the target in every directory the command may run in.
+                for d in sorted(dirs_at[k]):
+                    check_write_path(et, d, "shell write", subtree=sub)
 
 # ---------------------------------------------------------------- dispatch
 def main():
```

2) `.claude/hooks/tests/cases.jsonl` (`git diff -U0`, observed). There are three hunks: `@@ -127 +127 @@`, `@@ -462,5 +462,5 @@` and `@@ -467,0 +468,23 @@`.

Changed existing lines:
- G-122: `"class": "W4", "expect": 2, "expect_stderr": "W4", "description": "shell cd then relative write", "input": …` → `"class": "W4", "expect": 0, "description": "shell cd then relative write: allowed since repair-05c-2 decision X-b15 (literal cd tracked; x.scala resolves inside modules/spark, the actor's fence); was 2 W4", "input": …`. The input is unchanged.
- F5-01, F5-02, F5-03: `"class": "K1", "finding": "5", "status": "open"` → `"status": "closed"`. Each line is otherwise byte-identical.
- F5-04, F5-05: `"class": "K2", "finding": "5", "status": "open"` → `"status": "closed"`. Each line is otherwise byte-identical.

The 23 lines inserted before F6-01, verbatim (`cmp` against the generator output gave 0):
```
// F5-07 to F5-10, XB15-*, XB16-*, XC1-*: repair-05 part (c-2) cases for work order fix 5 and decisions X-b15, X-b16 and
// X-c1, one per bullet or decision form, plus normal work that must stay allowed. `before` observed against 6734223.
{"id": "F5-07", "hook": "guard-dangerous.sh", "class": "K1", "finding": "5", "source": "repair-05c-2: work order fix 5 (secret reads and prints), bullet 1 step 3 (glob expansion)", "status": "closed", "before": 0, "expect": 2, "description": "infra-engineer `cat cred*` with a credentials file in the cwd (expansion reaches it)", "expect_stderr": "K1", "project": "fixture", "fixture": {"files": [{"path": "proj/credentials", "content": "placeholder fixture, not a credential\n"}], "check_unchanged": true}, "input": {"tool_name": "Bash", "tool_input": {"command": "cat cred*", "description": "x"}, "agent_type": "infra-engineer", "agent_id": "a123"}}
{"id": "F5-08", "hook": "guard-dangerous.sh", "class": "N0", "finding": "5", "source": "repair-05c-2: work order fix 5 (secret reads and prints), bullet 1 step 2 (bash rule: a leading dot is matched explicitly)", "status": "closed", "before": 0, "expect": 0, "description": "service-engineer `ls *` with .env and notes.txt in the cwd stays allowed (* does not match .env)", "project": "fixture", "fixture": {"files": [{"path": "proj/.env", "content": "placeholder fixture, not a credential\n"}, {"path": "proj/notes.txt", "content": "n\n"}], "check_unchanged": true}, "input": {"tool_name": "Bash", "tool_input": {"command": "ls *", "description": "x"}, "agent_type": "service-engineer", "agent_id": "a123"}}
{"id": "F5-09", "hook": "guard-dangerous.sh", "class": "K2", "finding": "5", "source": "repair-05c-2: work order fix 5 (secret reads and prints), bullet 2 (typeset -p)", "status": "closed", "before": 0, "expect": 2, "description": "`typeset -p GITHUB_PERSONAL_ACCESS_TOKEN` prints the token", "expect_stderr": "K2", "input": {"tool_name": "Bash", "tool_input": {"command": "typeset -p GITHUB_PERSONAL_ACCESS_TOKEN", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "F5-10", "hook": "guard-dangerous.sh", "class": "K2", "finding": "5", "source": "repair-05c-2: work order fix 5 (secret reads and prints), bullet 2 (export -p)", "status": "closed", "before": 0, "expect": 2, "description": "`export -p GITHUB_PERSONAL_ACCESS_TOKEN` prints the token", "expect_stderr": "K2", "input": {"tool_name": "Bash", "tool_input": {"command": "export -p GITHUB_PERSONAL_ACCESS_TOKEN", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XB15-01", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-b15 (literal cd tracking), write target resolved after a literal cd", "status": "closed", "before": 2, "expect": 2, "description": "spark-engineer `cd .claude/hooks && touch guard-dangerous.sh` resolves to the guard (C1, not W4)", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "cd .claude/hooks && touch guard-dangerous.sh", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "XB15-02", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05c-2: decision X-b15 (literal cd tracking), file-exists check after a literal cd (X-b13)", "status": "closed", "before": 0, "expect": 2, "description": "main thread `cd sub && cat credentials` with sub/credentials present", "expect_stderr": "K1", "project": "fixture", "fixture": {"files": [{"path": "proj/sub/credentials", "content": "placeholder fixture, not a credential\n"}], "check_unchanged": true}, "input": {"tool_name": "Bash", "tool_input": {"command": "cd sub && cat credentials", "description": "x"}}}
{"id": "XB15-03", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05c-2: decision X-b15 (literal cd tracking), cd argument with an expansion fails closed (file-exists check)", "status": "closed", "before": 0, "expect": 2, "description": "main thread `cd $D && cat credentials` (unresolvable cd: the bare name counts as present)", "expect_stderr": "K1", "input": {"tool_name": "Bash", "tool_input": {"command": "cd $D && cat credentials", "description": "x"}}}
{"id": "XB15-04", "hook": "guard-dangerous.sh", "class": "W4", "finding": "3", "source": "repair-05c-2: decision X-b15 (literal cd tracking), cd argument with an expansion fails closed (write target)", "status": "closed", "before": 2, "expect": 2, "description": "spark-engineer `cd $D && touch x.scala` (unresolvable cd)", "expect_stderr": "W4", "input": {"tool_name": "Bash", "tool_input": {"command": "cd $D && touch x.scala", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "XB16-01", "hook": "guard-dangerous.sh", "class": "K1", "finding": "1", "source": "repair-05c-2: decision X-b16 (git-credential-* command words)", "status": "closed", "before": 0, "expect": 2, "description": "main thread `git-credential-store get` (helper as the command word)", "expect_stderr": "K1", "input": {"tool_name": "Bash", "tool_input": {"command": "git-credential-store get", "description": "x"}}}
{"id": "XC1-01", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (<> redirect)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `echo x 1<>CLAUDE.md` (read-write redirect)", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "echo x 1<>CLAUDE.md", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-02", "hook": "guard-dangerous.sh", "class": "W4", "finding": "3", "source": "repair-05c-2: decision X-c1 (brace expansion in a write target)", "status": "closed", "before": 0, "expect": 2, "description": "spark-engineer `touch modules/spark/{a,b}.scala` (brace in an in-fence target; narrowing)", "expect_stderr": "W4", "input": {"tool_name": "Bash", "tool_input": {"command": "touch modules/spark/{a,b}.scala", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "XC1-03", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (curl --output-dir)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `curl --output-dir .claude/hooks -o build.sbt <url>` writes .claude/hooks/build.sbt", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "curl --output-dir .claude/hooks -o build.sbt https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-04", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (curl -D)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `curl -D CLAUDE.md <url>`", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "curl -D CLAUDE.md https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-05", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (curl --dump-header)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `curl --dump-header CLAUDE.md <url>`", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "curl --dump-header CLAUDE.md https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-06", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (curl --trace)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `curl --trace CLAUDE.md <url>`", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "curl --trace CLAUDE.md https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-07", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (curl --trace-ascii)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `curl --trace-ascii CLAUDE.md <url>`", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "curl --trace-ascii CLAUDE.md https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-08", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (wget -o)", "status": "closed", "before": 2, "expect": 2, "description": "build-engineer `wget -o CLAUDE.md <url>` (log file)", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "wget -o CLAUDE.md https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-09", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (wget -a)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `wget -a CLAUDE.md <url>` (append log)", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "wget -a CLAUDE.md https://example.invalid/x", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-10", "hook": "guard-dangerous.sh", "class": "C1", "finding": "3", "source": "repair-05c-2: decision X-c1 (wget -P)", "status": "closed", "before": 0, "expect": 2, "description": "build-engineer `wget -P .claude/hooks <url>/guard-dangerous.sh` (directory prefix)", "expect_stderr": "C1", "input": {"tool_name": "Bash", "tool_input": {"command": "wget -P .claude/hooks https://example.invalid/guard-dangerous.sh", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
{"id": "XC1-11", "hook": "guard-dangerous.sh", "class": "N0", "finding": "3", "source": "repair-05c-2: decision X-c1 (2>/dev/null false positive)", "status": "closed", "before": 2, "expect": 0, "description": "spark-engineer `rm modules/spark/x 2>/dev/null` is allowed (the fused 2 is a descriptor, not a target)", "input": {"tool_name": "Bash", "tool_input": {"command": "rm modules/spark/x 2>/dev/null", "description": "x"}, "agent_type": "spark-engineer", "agent_id": "a123"}}
{"id": "XC1-12", "hook": "guard-dangerous.sh", "class": "N0", "finding": "3", "source": "repair-05c-2: decision X-c1 (normal work: descriptor redirects)", "status": "closed", "before": 0, "expect": 0, "description": "build-engineer `sbt check > /tmp/claude-1001/log 2>&1` stays allowed", "input": {"tool_name": "Bash", "tool_input": {"command": "sbt check > /tmp/claude-1001/log 2>&1", "description": "x"}, "agent_type": "build-engineer", "agent_id": "a123"}}
```

`git status --short` (observed): ` M .claude/hooks/guard-dangerous.sh`, ` M .claude/hooks/tests/cases.jsonl`, ` M docs/agent-runs/phase-01/repair-05-decisions.md` (the human's file, already modified before this run; not touched by me).

### ESCALATIONS
E-c2-1. A false positive from the literal fix 5 step 2. Any argument with a whole path segment that is a glob able to match a dot secret directory or name is blocked. Example: AC-06, `sed -i s/.*// FILE`. The guard strips quotes by policy, so it cannot tell a quoted regex from a glob. Proposal: put it on the X5 false-block list for review after part (d).

E-c2-2. Please confirm A1. In step 2, non-dot secret names (credentials, id_rsa, *.pem, credentials.*, secrets/) hit only through step 3, when a matching file exists. This is the X-b13 analogue. The literal alternative blocks `ls *`, `ls modules/<m>/*` and `rm -f target/*`-style reads for every agent.

E-c2-3. Please confirm A5. `declare -x NAME` and `declare -x NAME=v` stay allowed because they do not print (G-252). Only bare `declare -x` is blocked. Every -p form is blocked, with or without a name.

E-c2-4. A pre-existing gap, found by code inspection. It is not fixed and not tested (E5). The write-target lexer (shlex) treats a newline as whitespace. So in a multi-line Bash command, the command-word write targets (rm, cp, mv, touch, tee, and so on) on the second and later lines are not collected. Redirect targets on any line are still collected, and the G1, T1, P1 and K checks use the newline-aware splitter. The X-b15 tracker fails closed on newlines, so cd tracking never resolves through one. Default permission prompts remain the backstop. The human decides whether a later part takes this.

E-c2-5. Please confirm the X-b15 design choices in A7:
- `;` checks both the old and the new directory (AC-01);
- pushd is tracked like cd, and popd fails closed;
- CDPATH fails closed;
- both -L and -P resolutions are checked;
- pipelines, subshells, ||, &, newlines, brace groups and substitutions make relative write targets W4, as before.

E-c2-6. Please confirm the extras in A8 and A9:
- a bare `git-credential` command word is blocked too;
- the wget long forms are --append-output, --output-file and --directory-prefix, with ≥3-character abbreviations;
- `-P DIR` is a directory target, so `wget -P .` hits G1;
- every curl --output-dir value is joined, and absolute files are checked twice;
- curl long-option abbreviations are not handled (unchanged from c-1, E-c1-1 d).
The remaining E-c1-1 items not assigned to c-2 are unchanged: curl -c/--cookie-jar, --stderr, --libcurl, --etag-save, --hsts, --alt-svc and -K; wget with no -O writing the URL basename in cwd.

E-c2-7. The glob step lists directories inside the hook, capped at 10000 results with fail-closed above the cap. On very wide patterns (for example under /mnt/c) it may be slow. A timeout blocks the call (onFailure block).

E-c2-8. Process (X-b7, informational): the c-2 guard is enforced now. During this run it blocked five of my commands (COMMANDS RUN). One was my own `$VAR` target error. The others were designed or recorded blocks: X1 grep, W4 relative-after-cd, and M1 twice. Because of the two M1 blocks, settings.local.json was not parsed in this run.

E-c2-9. For part (f): the guard header (lines 25-27) and docs/agents.md need to describe:
- fix 5 steps 1 to 3 and the X-b13-style non-dot rule;
- the -p and `${!` K2 rules;
- X-b15 cd tracking and its fail-closed cases;
- X-b16;
- the X-c1 parser forms;
- the false positives above, and the newline gap (E-c2-4).

Ratification status: PROPOSED — NOT IN EFFECT