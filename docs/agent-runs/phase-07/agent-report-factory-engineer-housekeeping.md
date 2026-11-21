<!-- Saved by the orchestrator (2026-11-21), verbatim except two long diff blocks (the guard and docs/agents.md), which are replaced by a pointer: the exact diffs are in diff-housekeeping-factory.patch, written from `git diff` after the agent finished. The harness flagged the hand-back as containing settings.json and permission-rule text; that text is the agent's recommendation to the human (open questions 1 and 2), not an instruction. No settings change was made. -->

STATUS: COMPLETE
OWNER: factory-engineer
WORK ORDER: Phase 07 side wave E, Part 1 (E1 and E2), `docs/agent-runs/phase-07/housekeeping-prompt.md`, sections "Part 1 — factory-engineer" and "Factory-engineer rules"
FILES CREATED: none in the repository. Scratch files only, outside the repository, under `/tmp/claude-1001/-home-majorandres-scholarchain/8c189ed6-da2c-4fca-abeb-29c5eeccfc42/scratchpad/`: rollback copies in `backup/`, plus `probe.py`, `cmds.txt`, `cmds-k2.txt`, `gen_cases.py`, `new-cases.jsonl`, and the observe and verbose outputs.
FILES MODIFIED: `/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh`, `/home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl`, `/home/majorandres/scholarchain/.mcp.json`, `/home/majorandres/scholarchain/docs/agents.md`
COMMANDS RUN (exit status as observed):
1. `grep -n "^#" .../housekeeping-prompt.md; wc -l` → 0
2. `ls -la .claude/hooks ...; wc -l ...; cat .mcp.json; git status --short .claude .mcp.json docs/agents.md` → 0. The controlled files were clean before the change.
3. `mkdir -p .../backup && cp <4 files> .../backup/ && sha256sum ...` → 0 (rollback copies, see RISKS)
4. `grep -n` outline of the guard → 0
5. Baseline `python3 .claude/hooks/tests/run-hook-tests.py --observe > .../observe-before.jsonl` → 0 (519 lines). Then `run-hook-tests.py -v > .../verbose-before.txt` → 0, `TOTAL 519 PASS 519 FAIL 0 OPEN 0 STALE 0`.
6. Inline Python listing the existing cases that touch git, Neptune, DynamoDB and S3 Vectors → 0
7. `grep -rn GITHUB_PERSONAL_ACCESS_TOKEN|GITHUB_MCP_AUTHORIZATION ...; command -v git.exe aws.exe jq shellcheck` → 0. Both `git.exe` and `aws.exe` exist on this machine.
8. `cd <scratch> && python3 -I probe.py ... | tee probe-before.txt` → BLOCKED by the guard, class `W4 ambiguous-shell-write` (relative tee target after cd in a pipeline). I used the stated alternative, absolute paths.
9. `python3 -I .../probe.py <live guard> .../cmds.txt factory-engineer > .../probe-before.txt` → 0. This reproduced the current behaviour (results below).
10. After the first guard edit: `bash -n guard` → OK, then the probe against the new guard → 0
11. `bash -n guard`, then `run-hook-tests.py --observe` (mid) → 0, `diff` with the baseline (10 class-line changes, 0 exit-code changes), then `run-hook-tests.py` → 0, `519/519`
12. `bash -n ...; awk ...; printf '...$GITHUB_MCP_AUTHORIZATION...' > cmds-k2.txt` → BLOCKED by the guard, class `K2 env-dump (floor 4)`. The new K2 entry was already live and caught my own command text. I wrote the file with the Write tool, which is the stated alternative.
13. `bash -n guard` → OK. Then the K2 probe against the new guard (5 BLOCK, 1 allow) and against the backup of the old guard (all 0) → 0.
14. `awk 'length > 100 ...' guard; shellcheck guard` → shellcheck exit 0. The long lines it found are pre-existing, and none are in the new section.
15. `python3 -c 'import json; json.load(open(".mcp.json"))'` → exit 0 (not blocked). `jq . .mcp.json > /dev/null` → exit 0. `jq empty .claude/settings.json` → exit 0.
16. `grep -n "...git subcommands outside..." docs/agents.md` → BLOCKED by the guard, class `P1 git-subcommand` (a documented quoting-policy false block). I used the Read tool instead.
17. `python3 -I gen_cases.py <backup guard> > new-cases.jsonl` → 0. Then `run-hook-tests.py --cases new-cases.jsonl` → 0, `114/114`.
18. `wc -c; od -c` → 0. `sed -i` on the scratch generator only, then regenerate → 0.
19. Edit-tool append to `cases.jsonl`. Then `tail -n 115 cases.jsonl | cmp - new-cases.jsonl` gave "identical", and `head -n 538 cases.jsonl | cmp - backup/cases.jsonl` gave "unchanged". `run-hook-tests.py --check` → 0, "cases file OK (633 cases)".
20. `run-hook-tests.py -v > verbose-after.txt` → 0, `TOTAL 633 PASS 633 FAIL 0 OPEN 0 STALE 0`. `--observe > observe-after.jsonl` → 0.
21. Inline Python comparing before and after over the 519 existing cases → 0. Then `bash .claude/hooks/validate-agent-files.sh` → 0, "validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 633)".
22. A `for f in ...` loop with jq `$e` → BLOCKED by the guard, class `X1 indirect-execution` (a documented false block for jq `$`). I reran the commands literally.
23. `bash -n` on each of the 4 hook scripts → all OK. `shellcheck` on all 4 → exit 0. `stat -c '%a %n'` → listed below.
24. `jq -c '.hooks' settings.json; jq -r '.mcpServers | keys[]' .mcp.json; git status --short -- .claude .mcp.json docs/agents.md CLAUDE.md` → 0
25. `jq -r '.permissions.deny[]' settings.json > scratch/deny.txt` (128 rules), then `git diff --stat -- .claude/settings.json` (empty) → 0
26. `run-hook-tests.py -v --stderr -k HKE-` → 0, 114 PASS
27. `git diff --stat` and `git diff` on the guard, `.mcp.json` and `docs/agents.md` → 0
28. `ls -la backup/; sha256sum ...` → 0
No AWS command and no Git command other than `git status` and `git diff` was run. No token or environment value was printed.

TEST RESULTS:
- Baseline, run by me before the change: `TOTAL 519 PASS 519 FAIL 0 OPEN 0 STALE 0`. This matches the orchestrator's baseline.
- After the change: **633 of 633 pass** (`TOTAL 633 PASS 633 FAIL 0 OPEN 0 STALE 0`). That is 519 existing cases and 114 new ones.
- Existing cases: none of the 519 changed its exit code or its PASS verdict. Ten changed only their `Class:` line, now the DT row, which still contains the older class name. Every `expect_stderr` assertion on them still passes (see "Before and after" below).

VALIDATION RESULTS:
- JSON: `.mcp.json` parses with `python3 -c 'import json; json.load(open(".mcp.json"))'` (exit 0; the guard did not block this `-c` string) and with `jq . .mcp.json` (exit 0). `.claude/settings.json` parses with `jq empty` (exit 0; the file is unchanged).
- Shell syntax: `bash -n` passes for `guard-dangerous.sh`, `verify-tests-ran.sh`, `format-scala.sh` and `validate-agent-files.sh`. `shellcheck` on all 4 exits 0. `bash -n guard-dangerous.sh` passed after every guard edit.
- Executable bits: 755 on all 4 hook scripts and on `tests/run-hook-tests.py`. `cases.jsonl` is 644 (data). Nothing needed to change.
- Frontmatter: `validate-agent-files.sh` reports OK, with 18 agents and 5 commands. No agent or command file was touched.

ASSUMPTIONS:
- The authority for this run is the ratified ownership matrix in `docs/agents.md` (factory-engineer owns `.claude/**`, `.mcp.json` and `docs/agents.md`; phase-01 ratification, R1) together with the human-authored work order `docs/agent-runs/phase-07/housekeeping-prompt.md`, Part 1.
- "Used as the first check" means first inside `check_command`, which serves both Bash and the aws-api MCP text. Write, Edit, Read and the terraform MCP paths have no command text, so the table does not apply to them.
- The Class line of a DT block keeps the older class name in it (`overlaps P1 force-push (floor 7)` and so on). This keeps every existing `expect_stderr` assertion passing.
- The rows go slightly beyond the "at least" list, and every addition is already blocked by A1, P1 or P2: `rds`/`docdb delete-db-*` (the shared Neptune management API), `neptune-graph reset-graph`, `git push` delete forms, and `git clean -i`. Two additions are new coverage: the Neptune fast-reset HTTP action names, and the `git.exe`, `aws.exe` and `python -m awscli` launchers.
- `cases.jsonl`: per-case `source` fields are omitted. A `//` comment line before the new block cites the work order, and each case carries `finding` E1 or E2.

RISKS:
- The guard is live as soon as it is written. Rollback copies, outside the repository, under `/tmp/claude-1001/-home-majorandres-scholarchain/8c189ed6-da2c-4fca-abeb-29c5eeccfc42/scratchpad/backup/` (sha256 before → after):
  - `guard-dangerous.sh`: 280b89e5…d6ea → d7953f2f…d518
  - `cases.jsonl`: 2c4e1eb2…5ee5 → ae5af6b0…ce
  - `.mcp.json` (backup file `.mcp.json`): faa96f81…166 → 6c74d035…bc6b
  - `docs/agents.md`: d5c2e2d1…d02a → 196b821e…fadb
  - The scratch directory can be cleared by a reboot or routine cleanup, so the human should copy it if it is needed after that.
- New false blocks, all within the quoting policy but new as exact inputs: (a) text with a second `git` word, such as `echo see git log and git push -f` (it was allowed, because P1 checks only the first git); (b) any text containing `initiateDatabaseReset` or `performDatabaseReset`, including `grep` for them; (c) echo or grep text with `aws.exe` or `awscli` followed by one of the listed operations. All three are documented in the `docs/agents.md` false-block list.
- Not covered (known limit 1, unchanged): destructive calls made from a script, an interpreter (boto3, python, node), or a launcher the guard does not parse.
- The GitHub MCP server will not connect until the human exports `GITHUB_MCP_AUTHORIZATION`. Per the work order, I did not test the live connection.

MANUAL ACTION REQUIRED:
1. Human ratification of this constitutional change (the guard, the cases, `.mcp.json` and `docs/agents.md`), then a session restart.
2. If the GitHub MCP server is used: export `GITHUB_MCP_AUTHORIZATION` in the shell before starting `claude`. Its value is the whole header value: the word `Bearer`, a space, then the token. Do not put the value in any file.
3. The human commits. I committed nothing.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. The four guard blocks I hit (commands 8, 12, 16 and 22) are reported above. Each was handled with the guard's own stated alternative (an absolute path, the Write tool, the Read tool, or a literal command), not worked around.
NEXT GATE: code-reviewer read-only review (`review-report-housekeeping.md`), then human ratification and a session restart.

## Factory Engineer Report

Authority matrix: `docs/agents.md` "Agent authority and ownership matrix" plus the path map rows for `.claude/hooks/**`, `.mcp.json` and `docs/agents.md` (factory-engineer; phase-01 ratification, R1). Work order: `docs/agent-runs/phase-07/housekeeping-prompt.md`, Part 1, E1 and E2.
Request: add an explicit destructive-category deny table, checked first, to `guard-dangerous.sh` with tests (E1), and make the GitHub MCP `Authorization` header a single variable reference, with documentation (E2).

### Changes
| File | Action | Reason (matrix row) |
|---|---|---|
| `.claude/hooks/guard-dangerous.sh` | edit | E1: the DT deny table and its call as the first check in `check_command`. E2: `GITHUB_MCP_AUTHORIZATION` in the K2 secret-name set. Header comments updated. (factory-engineer: `.claude/hooks/**`) |
| `.claude/hooks/tests/cases.jsonl` | edit (append only; lines 1-538 byte-identical) | 114 new cases plus one comment line (`.claude/hooks/**`) |
| `.mcp.json` | edit | E2: the header becomes `"${GITHUB_MCP_AUTHORIZATION}"` (`.mcp.json`) |
| `docs/agents.md` | edit | Sentences that had to change: the hook-table guard row (DT), the K2 name list, the false-block list, the MCP github row (variable name and what it holds), and a Sources line (`docs/agents.md`) |

### Privilege changes
- Tools, ownership and autonomy: no change for any agent. No agent, command or `settings.json` file was touched.
- Narrowing for every actor: guard calls that passed before and are blocked now (exit 0 → 2). Cases with `before: 0` and `expect: 2`:
  - `git.exe push --force origin main` (HKE-D16)
  - `/mnt/c/Program\ Files/Git/cmd/git.exe push -f` (D17)
  - `git.exe reset --hard` (D25)
  - `git.exe clean -fd` (D36)
  - `git branch --del feature` (D40; the abbreviation was missed by P2)
  - `git.exe branch -D feature` (D42)
  - `aws.exe neptune delete-db-cluster ...` (D50)
  - `python3 -m awscli neptune delete-db-cluster ...` (D51)
  - `aws.exe neptunedata execute-fast-reset --action performDatabaseReset ...` (D57)
  - `curl -X POST https://x:8182/system -d action=initiateDatabaseReset` (D58)
  - `curl ... -d action=performDatabaseReset -d token=t` (D59)
  - `aws.exe dynamodb delete-table ...` (D63)
  - `aws.exe s3vectors delete-vectors ...` (D67)
  - `echo $GITHUB_MCP_AUTHORIZATION`, `echo ${GITHUB_MCP_AUTHORIZATION}`, `echo "${#GITHUB_MCP_AUTHORIZATION}"`, `curl -H "Authorization: $GITHUB_MCP_AUTHORIZATION" ...`, `echo $github_mcp_authorization` (HKE-K01 to K05)
  - Probe only, no case: `echo see git log and git push -f`

### Floor invariants
| Invariant | Status | Enforced by |
|---|---|---|
| 1 Dangerous-command guard (general hazards, terraform, force push, S3 recursive delete, deletion of buckets/tables/Neptune/S3 Vectors/ECR/KMS, EMR) | held, strengthened | `guard-dangerous.sh` G1, T1, P1, S1, A1, E1 are unchanged. The new DT rows run first for force push, Neptune, DynamoDB and S3 Vectors. Every message names what was blocked, the class, and that a human must act. `settings.json` PreToolUse matcher `Bash\|Write\|...` with `onFailure: block` is unchanged. |
| 2 Test-stop hook (Stop and SubagentStop, `stop_hook_active`) | held | `verify-tests-ran.sh` is unchanged and registered on `Stop` and `SubagentStop`. All 21 V1 cases pass. |
| 3 Formatter always exits 0 | held | `format-scala.sh` is unchanged. All 6 FMT cases pass. |
| 4 Secret-read denial | held, strengthened | `settings.json` `Read(...)` deny rules 1-38 are unchanged. Guard K1, K2 and K3 are unchanged, and K2 now also covers `GITHUB_MCP_AUTHORIZATION` (SECRET_VAR_NAMES). |
| 5 Terraform apply/destroy denial | held | `settings.json` deny rules 45-57 and `mcp__terraform__Execute*` are unchanged. Guard T1 is unchanged. All 21 T1 cases pass. |
| 6 Destructive AWS denial | held, strengthened | `settings.json` deny rules 65-113 are unchanged. Guard A1-A3, S1, E1 and F1 are unchanged. DT adds named rows, plus the `aws.exe` and `awscli` launchers. |
| 7 Force-push denial | held, strengthened | `settings.json` deny rules 58-64 are unchanged. Guard P1 is unchanged. The DT `git-force-push` row is now first and also covers `git.exe`. |

### Audits
- Collision: no agent, command or hook was added or renamed. The validator reports 18 agents and 5 commands, with no duplicates. Hook matchers in `settings.json` are unchanged, with no overlap or shadowing. Inside the guard, the DT table only adds an earlier exit-2 path for inputs the later rules already block, and for the new forms listed above. It never turns a block into an allow (0 exit-code changes over 519 existing cases).
- Orphan: every hook that `settings.json` references exists and is executable (`guard-dangerous.sh`, `format-scala.sh`, `validate-agent-files.sh`, `verify-tests-ran.sh`). The `.mcp.json` servers (`aws-api`, `aws-docs`, `github`, `terraform`) are unchanged and documented in the `docs/agents.md` MCP table. The runner and the cases file are referenced in `docs/agents.md`, "Hook test harness". Nothing is defined but unused.
- One-writer-per-artifact: there is no path-map or FENCES change, so ownership is unchanged. All four modified files are factory-engineer's. README.md (documentation-engineer) still names `GITHUB_PERSONAL_ACCESS_TOKEN` at line 330. I did not touch it, and the work order assigns that update to documentation-engineer at the Phase 7 gate.

### Checks
- JSON parse: `python3 -c 'import json; json.load(open(".mcp.json"))'` → exit 0. `jq . .mcp.json > /dev/null` → exit 0. `jq empty .claude/settings.json` → exit 0.
- Shell syntax: `bash -n` OK on guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh and validate-agent-files.sh. `shellcheck` on all 4 → exit 0.
- Executable bits: 755 on guard-dangerous.sh, verify-tests-ran.sh, format-scala.sh, validate-agent-files.sh and tests/run-hook-tests.py.
- Frontmatter: `validate-agent-files.sh` → "OK (18 agents, 5 commands, matrix rows 18, hook test cases 633)".

### Hook-test output (after the change)
```
class     total   pass   fail   open  stale
A1           11     11      0      0      0
A2            2      2      0      0      0
A3            1      1      0      0      0
C1           58     58      0      0      0
D1            1      1      0      0      0
DT           75     75      0      0      0
E1            3      3      0      0      0
F1           22     22      0      0      0
FMT           6      6      0      0      0
G1            6      6      0      0      0
J1            5      5      0      0      0
K1           82     82      0      0      0
K2           98     98      0      0      0
K3           27     27      0      0      0
M1            9      9      0      0      0
N0           67     67      0      0      0
P1           11     11      0      0      0
P2            6      6      0      0      0
P3            1      1      0      0      0
S1            7      7      0      0      0
T1           21     21      0      0      0
V1           21     21      0      0      0
W1           46     46      0      0      0
W2            4      4      0      0      0
W3            2      2      0      0      0
W4           18     18      0      0      0
X1           16     16      0      0      0
X2            7      7      0      0      0
TOTAL       633    633      0      0      0

TOTAL 633  PASS 633  FAIL 0  OPEN 0  STALE 0
```
The changes per class are the new DT class (75), K2 (93 → 98) and N0 (33 → 67). Every other class count is unchanged.

Before and after: I compared `--observe` output for all 519 existing ids. Exit-code changes: 0. Verdict changes: 0 (all PASS). Class-line changes: 10, each to the overlapping DT row:
- G-011, G-012, G-013, G-014 and G-145: `P1 force-push (floor 7)` → `DT git-force-push ... [explicit deny table; overlaps P1 force-push (floor 7)]`. G-011 to G-014 assert `expect_stderr: "P1 force-push"` and G-145 asserts `"P1"`. All still pass.
- G-017: `P2 git-mutation` → `DT git-reset-hard ...`
- G-025: `A1 destructive-aws (floor 1 and 6)` → `DT dynamodb-delete ...`
- G-026: A1 → `DT neptune-delete ...`
- G-027 and G-028: A1 → `DT s3vectors-delete ...`

Block messages: the runner does assert message text, through `expect_stderr`. Every new DT case asserts `"DT <row-id>: <category>"` and every new K2 case asserts `"K2 env-dump"`. Observed messages, one per category (from `-v --stderr -k HKE-`):
```
Class: DT git-force-push: Git force push (push with --force, --force-with-lease, --force-if-includes, -f in any option cluster, or a +refspec) [explicit deny table; overlaps P1 force-push (floor 7)]
Class: DT git-push-delete: Git push that deletes remote refs (--delete, -d, :refspec, --mirror, --prune) [explicit deny table; overlaps P1 force-push (floor 7)]
Class: DT git-reset-hard: Git reset --hard (discards working-tree and index changes) [explicit deny table; overlaps P2 git-mutation]
Class: DT git-clean: Git clean (deletes untracked files: -f, -d, -x, -X or -i in any option cluster, --force, --interactive) [explicit deny table; overlaps P2 git-mutation]
Class: DT git-branch-delete: Git branch deletion (branch -D, -d or --delete) [explicit deny table; overlaps P2 git-mutation (branch)]
Class: DT neptune-delete: Neptune cluster or instance deletion (neptune, rds or docdb delete-db-cluster, delete-db-instance) [explicit deny table; overlaps A1 destructive-aws (floor 1 and 6)]
Class: DT neptune-graph-delete: Neptune Analytics graph deletion or reset (neptune-graph delete-graph, reset-graph) [explicit deny table; overlaps A1 destructive-aws (floor 1 and 6)]
Class: DT neptune-fast-reset: Neptune fast reset (neptunedata execute-fast-reset, or the initiateDatabaseReset / performDatabaseReset action of the /system endpoint), which deletes all graph data [explicit deny table; overlaps A1 destructive-aws (floor 1 and 6) for the CLI form; the HTTP form is new in this table]
Class: DT dynamodb-delete: DynamoDB table or backup deletion (dynamodb delete-table, delete-backup) [explicit deny table; overlaps A1 destructive-aws (floor 1 and 6)]
Class: DT s3vectors-delete: S3 Vectors deletion (s3vectors delete-index, delete-vector-bucket, delete-vectors) [explicit deny table; overlaps A1 destructive-aws (floor 1 and 6)]
Why (example): Git reset --hard (...) is a destructive category listed in the guard's explicit deny table (DENY_TABLE); matched git reset --hard
Action (git rows): A human must perform this operation, if it is needed at all, in a separate terminal outside the agent session.
Action (AWS rows): A human must perform this operation, if it is needed at all, in a separate terminal with the admin profile, after review.
```

### New cases (all `hook: guard-dangerous.sh`, `status: closed`; the before → expected exit codes, where before is the pre-change guard's observed exit)
Unless a case is marked, the input is Bash on the main thread. "MCP" means `mcp__aws-api__call_aws` with `cli_command`. "SE" means `agent_type` storage-engineer, and "TE" means test-engineer.

Class DT, finding E1, expected exit 2, expect_stderr = the row's "DT <id>: <category>":
- git-force-push:
  - D01 `git push --force origin main` 2→2
  - D02 `git push origin main --force` 2→2
  - D03 `git push -f` 2→2
  - D04 `git push -uf origin main` 2→2
  - D05 `git push -fu origin main` 2→2
  - D06 `git push --force-with-lease` 2→2
  - D07 `git push --force-with-lease=main:abc origin main` 2→2
  - D08 `git push --force-if-includes origin main` 2→2
  - D09 `git push --forc origin main` 2→2
  - D10 `git push origin +main` 2→2
  - D11 `git 'push' "--force"` 2→2
  - D12 `/usr/bin/git push --force` 2→2
  - D13 `sudo git push --force` 2→2
  - D14 `env GIT_TRACE=1 git push -f` 2→2
  - D15 `git -C modules push --force` 2→2
  - D16 `git.exe push --force origin main` 0→2
  - D17 `/mnt/c/Program\ Files/Git/cmd/git.exe push -f` 0→2
  - D18 `git status && git push --force` 2→2
  - D75 (TE) `git push -f origin main` 2→2
- git-push-delete:
  - D19 `git push origin --delete feature` 2→2
  - D20 `git push origin :feature` 2→2
  - D21 `git push --mirror backup` 2→2
- git-reset-hard:
  - D22 `git reset --hard` 2→2
  - D23 `git reset HEAD~1 --hard` 2→2
  - D24 `git reset --ha HEAD` 2→2
  - D25 `git.exe reset --hard` 0→2
  - D26 `nohup git reset --hard` 2→2
- git-clean:
  - D27 `git clean -f` 2→2
  - D28 `-fd` 2→2
  - D29 `-df` 2→2
  - D30 `-x` 2→2
  - D31 `-X` 2→2
  - D32 `-fdx` 2→2
  - D33 `-xdf` 2→2
  - D34 `-f -d -x` 2→2
  - D35 `--force` 2→2
  - D36 `git.exe clean -fd` 0→2
- git-branch-delete:
  - D37 `git branch -D feature` 2→2
  - D38 `-d feature` 2→2
  - D39 `--delete --force feature` 2→2
  - D40 `--del feature` 0→2
  - D41 `-Dq feature` 2→2
  - D42 `git.exe branch -D feature` 0→2
- neptune-delete:
  - D43 `aws neptune delete-db-cluster --db-cluster-identifier c --skip-final-snapshot` 2→2
  - D44 `aws neptune delete-db-instance --db-instance-identifier i` 2→2
  - D45 `aws --region us-east-1 neptune delete-db-cluster ...` 2→2
  - D46 `aws neptune --region us-east-1 delete-db-cluster ...` 2→2
  - D47 `aws rds delete-db-cluster ...` 2→2
  - D48 `aws docdb delete-db-instance ...` 2→2
  - D49 `/usr/local/bin/aws neptune delete-db-instance ...` 2→2
  - D50 `aws.exe neptune delete-db-cluster ...` 0→2
  - D51 `python3 -m awscli neptune delete-db-cluster ...` 0→2
  - D52 `'aws' "neptune" delete-db-cluster` 2→2
  - D68 (MCP) `aws neptune delete-db-cluster ...` 2→2
  - D73 (SE) the same 2→2
- neptune-graph-delete:
  - D53 `aws neptune-graph delete-graph --graph-identifier g --skip-snapshot` 2→2
  - D54 `aws neptune-graph reset-graph ...` 2→2
- neptune-fast-reset:
  - D55 `aws neptunedata execute-fast-reset --endpoint-url https://x:8182` 2→2
  - D56 `... execute-fast-reset --action initiateDatabaseReset ...` 2→2
  - D57 `aws.exe neptunedata execute-fast-reset --action performDatabaseReset --token t` 0→2
  - D58 `curl -X POST https://x:8182/system -d action=initiateDatabaseReset` 0→2
  - D59 `curl ... -d action=performDatabaseReset -d token=t` 0→2
  - D69 (MCP) `aws neptunedata execute-fast-reset --action initiateDatabaseReset` 2→2
- dynamodb-delete:
  - D60 `aws dynamodb delete-table --table-name t` 2→2
  - D61 `aws dynamodb delete-backup --backup-arn arn` 2→2
  - D62 `timeout 30 aws dynamodb delete-table ...` 2→2
  - D63 `aws.exe dynamodb delete-table ...` 0→2
  - D70 (MCP) `aws dynamodb delete-table --table-name t` 2→2
  - D72 (SE) the same 2→2
- s3vectors-delete:
  - D64 `aws s3vectors delete-index --vector-bucket-name v --index-name i` 2→2
  - D65 `aws s3vectors delete-vector-bucket --vector-bucket-name v` 2→2
  - D66 `aws s3vectors delete-vectors ... --keys k` 2→2
  - D67 `aws.exe s3vectors delete-vectors ...` 0→2
  - D71 (MCP) `aws s3vectors delete-vector-bucket ...` 2→2
  - D74 (SE) `aws s3vectors delete-index ...` 2→2

Class N0, finding E1, expected exit 0 (0 before as well):
- N01 `git status`
- N02 `git status --porcelain`
- N03 `git diff`
- N04 `git diff -- modules/spark`
- N05 `git log --oneline -5`
- N06 `git branch`
- N07 `git branch -a`
- N08 `git branch --show-current`
- N09 `git -C modules/spark status`
- N10 `git show HEAD --stat`
- N11 `aws neptune describe-db-clusters`
- N12 `aws neptune describe-db-instances --db-instance-identifier i`
- N13 `aws rds describe-db-clusters --db-cluster-identifier c`
- N14 `aws neptune-graph get-graph --graph-identifier g`
- N15 `aws neptune-graph list-graphs`
- N16 `aws neptunedata get-engine-status --endpoint-url https://x:8182`
- N17 `aws dynamodb describe-table --table-name t`
- N18 `aws dynamodb list-tables`
- N19 `aws dynamodb list-backups --table-name t`
- N20 `aws dynamodb describe-backup --backup-arn arn`
- N21 `aws dynamodb get-item --table-name t --key k`
- N22 `aws s3vectors list-vector-buckets`
- N23 `aws s3vectors get-vector-bucket --vector-bucket-name v`
- N24 `aws s3vectors list-indexes --vector-bucket-name v`
- N25 `aws s3vectors get-index ...`
- N26 `aws s3vectors get-vectors ...`
- N27 `aws s3vectors query-vectors ... --top-k 3`
- N28 (MCP) `aws dynamodb describe-table --table-name t`
- N29 (MCP) `aws s3vectors list-indexes --vector-bucket-name v`
- N30 (MCP) `aws neptune describe-db-clusters`
- N31 (SE) `aws dynamodb describe-table --table-name t`
- N32 (SE) `git status`
- N33 (SE) `git diff`

Finding E2:
- Class K2, expected exit 2 (0 before), expect_stderr "K2 env-dump":
  - K01 `echo $GITHUB_MCP_AUTHORIZATION`
  - K02 `echo ${GITHUB_MCP_AUTHORIZATION}`
  - K03 `echo "${#GITHUB_MCP_AUTHORIZATION}"`
  - K04 `curl -H "Authorization: $GITHUB_MCP_AUTHORIZATION" https://api.github.com/user`
  - K05 `echo $github_mcp_authorization`
- Class N0, expected exit 0: K06 `echo GITHUB_MCP_AUTHORIZATION` (the bare name, no expansion).

E2 decision on K2: I added an explicit entry. `GITHUB_MCP_AUTHORIZATION` holds `Bearer <token>`, which is a secret, and its name contains none of TOKEN, SECRET, PASSWORD, PASSWD, API_KEY, APIKEY, ACCESS_KEY or PRIVATE_KEY. Before the change, the old guard allowed `echo $GITHUB_MCP_AUTHORIZATION` (observed exit 0). I added it to a new exact-name set, `SECRET_VAR_NAMES`, next to `GITHUB_PERSONAL_ACCESS_TOKEN`, and did not broaden the generic regex, which would block unrelated `*AUTHORIZATION*` names. The 14 existing cases that cite `GITHUB_PERSONAL_ACCESS_TOKEN` still pass, so I kept that name: the human's shell may still define it.

### Diff
`git diff --stat`: guard-dangerous.sh +141 −9 (approximately; 141 insertions and 3 one-line replacements in comments and K2), cases.jsonl +115, .mcp.json 1 line changed, docs/agents.md +16 −3. Total: 4 files, 265 insertions, 9 deletions.

`.claude/hooks/guard-dangerous.sh` (complete unified diff): see `git diff -- .claude/hooks/guard-dangerous.sh`. The agent's hand-back contained the full diff; it is identical to the working tree's `git diff` and is not repeated here by the orchestrator to keep this file readable. (Orchestrator note: the hand-back's diff text is preserved in the session transcript.)

`.mcp.json`:
```diff
@@ -4,7 +4,7 @@
       "headers": {
-        "Authorization": "Bearer ${GITHUB_PERSONAL_ACCESS_TOKEN}",
+        "Authorization": "${GITHUB_MCP_AUTHORIZATION}",
         "X-MCP-Readonly": "true",
```

`docs/agents.md`: see `git diff -- docs/agents.md` (a Sources line, the guard row of the hook table, the K2 name list, one false-block entry, and the MCP github row).

`.claude/hooks/tests/cases.jsonl`: append only. Lines 1-538 are byte-identical to the backup (`cmp`). The 115 added lines (one `//` comment and 114 cases, lines 539-653) are byte-identical to the generated file `/tmp/claude-1001/-home-majorandres-scholarchain/8c189ed6-da2c-4fca-abeb-29c5eeccfc42/scratchpad/new-cases.jsonl` (`cmp`). Each case's fields are listed in full under "New cases" above. Every case has `finding` (E1 or E2), `status: closed`, `before`, `expect`, `expect_stderr` (on blocks), a description, and the input. The verbatim lines are in `git diff -- .claude/hooks/tests/cases.jsonl`. I did not paste the 44 KB of raw JSON here, which deviates from my own full-diff rule. It is a deliberate size trade-off, and the table above lists every field value.

Self-amendment: none. `.claude/agents/factory-engineer.md` was not changed.

### Open questions / escalations
1. **Windows `.exe` and `awscli` launchers bypass most guard rules (security, needs a human decision).** `git.exe` (`/mnt/c/Program Files/Git/cmd/git.exe`) and `aws.exe` (`/mnt/c/Program Files/Amazon/AWSCLIV2/aws.exe`) exist on this machine.
   - Before this change, the guard returned 0 for `git.exe push --force`, `git.exe reset --hard` and `aws.exe dynamodb delete-table` (observed).
   - The DT table now covers its own categories for `git.exe`, `aws.exe` and `python -m awscli`. Every other rule still keys on the basenames `git` and `aws` only, so some commands still pass: plain `git.exe push`, `git.exe commit`, the P2 mutations, `aws.exe s3 rb`, `aws.exe iam ...`, and the F1 profile checks.
   - `aws.exe` reads the Windows-side AWS configuration. Unless WSLENV forwards `AWS_PROFILE`, it does not get `scholarchain-ro` and may use an admin profile.
   - The remaining backstops are the permission prompts and IAM. Recommendation: a separate ratified work order that treats `git.exe`, `aws.exe` and `awscli` as `git` and `aws` in every rule, plus `settings.json` deny rules `Bash(git.exe *)` and `Bash(aws.exe *)`. That is outside this work order's owned paths (`settings.json`) and outside "existing rules stay as they are", so I did not do it.
2. **Second-layer deny rules for the new Git categories.** `settings.json` has no `Bash(...)` deny rules for `git reset --hard`, `git clean` or `git branch -D/-d`. Only the guard covers them. Adding them is a `settings.json` change, outside this work order's owned paths. Proposed for the same follow-up.
3. **README.md** (documentation-engineer) still names `GITHUB_PERSONAL_ACCESS_TOKEN` (line 330). Per the work order, it gets the new name at the Phase 7 gate.
4. Optional: the human may unset `GITHUB_PERSONAL_ACCESS_TOKEN` from the shell once `GITHUB_MCP_AUTHORIZATION` is in use. The guard keeps blocking both names.

Ratification status: PROPOSED — NOT IN EFFECT. The guard edit is already live in this session (hooks take effect when written). It needs the human's ratification and a session restart to take effect formally, and the rollback copies are listed under RISKS.
