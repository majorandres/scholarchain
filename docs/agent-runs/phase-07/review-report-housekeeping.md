STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 07 side wave E (housekeeping), read-only review of Part 1 (factory-engineer: E1 deny table, E2 `.mcp.json` header) and Part 2 (dataset-engineer: E3 schema versions), per `docs/agent-runs/phase-07/housekeeping-prompt.md`, section "Then", plus the orchestrator's checklist items 1 to 7.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: These are reported, not observed. Hook tests: 519 of 519 before and 633 of 633 after (`docs/agent-runs/phase-07/logs/housekeeping-hook-tests-{before,after}.txt`). `validate-agent-files.sh` OK (18 agents, 5 commands, 633 cases). `python3 datasets/scripts/validate_manifest.py` OK (datasets=4 samples=5). `.mcp.json` parses with `python3` and `jq`. I did not run any of these commands.
VALIDATION RESULTS:
- Item 1 (DT works, runs first, and has tests): verified by reading the code. `check_deny_table(norm, what)` is the first statement after setup in `check_command` (`/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh:1490-1492`). `main()` sends both Bash (`:1943`) and `mcp__aws-api__*` text (`:1951-1954`) to `check_command`, with no earlier check. DT can only call `block()` (exit 2). It never returns an allow, so it cannot loosen any later rule. Every work-order category has a row, at least one HKE-D case, and an `expect_stderr` of the form "DT <row>: <category>". I traced these forms by hand and DT catches each one: `--force` after the refspec; `-uf`/`-fu`; quoted words; `sudo`/`env`/`nohup`/`timeout` wrappers; absolute paths; `git -c x=y push --force`; `git --git-dir=.git push -f` and `git --git-dir .git push -f`; `git --namespace n push -f` (old P1 misses this one); `aws --profile x neptune delete-db-cluster`; `aws s3vectors --region r delete-vectors`; `aws s3vectors --no-paginate delete-vectors`; `aws --cli-connect-timeout=5 s3vectors delete-vectors`; uppercase forms (DT lowercases); and `cmd.exe /c "git push -f"`.
- Allowed neighbours: by static trace, none of `git status`, `git diff`, `git log`, `git show`, `git branch`, `git branch -a`, `git branch --show-current`, or any `describe-*`/`get-*`/`list-*` on the four services hits a DT row. HKE-N01 to N33 cover them, and the after log shows them PASS at exit 0. The only new false blocks are the ones the agent disclosed and `docs/agents.md` lists: a second `git`/`aws` word in the same segment, and the text `initiateDatabaseReset`/`performDatabaseReset`. `git log --grep "git push -f"` is a new false block of this kind. A pipeline like `... | grep "git push -f"` was already blocked by P1.
- Item 2 (existing results unchanged): `cases.jsonl` changed only by an appended hunk (`@@ -536,3 +536,118 @@`). Lines 1-538 are unchanged, so every `expect` and `expect_stderr` is unchanged. Both logs list the first 519 ids in the same order, all `PASS`, with `exp` equal to `got`. Neither log has a FAIL, STALE or OPEN line. The verbose logs do not print `Class:` lines, so I could not see the "10 class-line changes" directly. A grep of the existing cases for DT-matching inputs finds exactly G-011, G-012, G-013, G-014, G-017, G-025, G-026, G-027, G-028 and G-145. That agrees with the agent's list. G-015, F4-01 and F4-10 do not hit DT, which is correct. The `expect_stderr` assertions have become less meaningful, though: see finding 2.
- Item 3 (nothing removed or weakened): the guard diff only adds lines, apart from three replaced lines. Two are header comments. The third is the K2 test, where `name.upper() == "GITHUB_PERSONAL_ACCESS_TOKEN"` became `name.upper() in SECRET_VAR_NAMES`, and that set still contains the old name. P1, P2, A1, F1, K2 and check_indirection are unchanged. `settings.json` is not modified (it is absent from git status).
- Item 4 (`.mcp.json`): `/home/majorandres/scholarchain/.mcp.json:7` is exactly `"Authorization": "${GITHUB_MCP_AUTHORIZATION}"`. No literal secret-like value appears anywhere in the file. In `docs/agents.md` (MCP github row, K2 paragraph) the variable is documented by name and shape only ("Bearer", a space, then the token), with no value. K2 now blocks `$`, `${}` and `${#}` expansion of the name in any case (HKE-K01 to K05). `printenv`, `declare -p` and the other print forms were already blocked for every name.
- Item 5 (schema versions): I checked every value against its cited source.
  - Crossref `1.0.0`: all 5 files in `datasets/raw/sample-cache/crossref/` contain `"message-version":"1.0.0"`, and the file names match the note.
  - DBLP: `dblp-2023-06-28.dtd` with MD5 `96e4283e71886dec2173718957293648` matches `datasets/dataset-manifest.yaml:95-99`. The note correctly describes `md5_source` as cited through P3-19. The DOCTYPE claim matches `:76`.
  - ORCID `v3.0`: matches the manifest (`:361`, `:364` "observed as reachable, not documented", `:518`), `datasets/scripts/fetch_samples.py:238` and `datasets/scripts/fetch_enrichment.py:424`.
  - OpenAlex is marked UNVERIFIED. I confirmed that the only `version` keys in `datasets/raw/sample-cache/openalex/*.json` are location values (`publishedVersion`, `submittedVersion`, `acceptedVersion`, null). The base URL matches the manifest (`:161`) and `fetch_samples.py:216`, and the fetch date matches the provenance (`:502`).
  - No value is invented.
- Item 6 (ownership): the factory diff touches only `.claude/hooks/guard-dangerous.sh`, `.claude/hooks/tests/cases.jsonl`, `.mcp.json` and `docs/agents.md`. The dataset diff touches only `datasets/schemas/{crossref,dblp,openalex,orcid}.md`, which are all of the files in that directory. The `docs/agents.md` edits are a Sources bullet, the guard row of the hook table, the K2 name list, one false-block bullet and the MCP github row. Each records the new behaviour, and the Sources bullet follows the file's existing convention.
ASSUMPTIONS:
- The patch files are the working-tree diffs. I spot-checked the guard DT section (`:1360-1492`), `.mcp.json` and the four schema notes against the patches, and they match.
- I assumed op-level options placed before the operation (`aws s3vectors --vector-bucket-name v delete-vectors`) are rejected by the AWS CLI. Its service parser would take `v` as the operation and fail with "invalid choice". This is reasoning about argparse, not something I ran, so I do not report it as a bypass.
- Findings 1 and 3 come from static traces of the guard code. I executed nothing.
RISKS:
- `README.md:330` (documentation-engineer) still tells the human to use `GITHUB_PERSONAL_ACCESS_TOKEN`. With the new `.mcp.json`, the GitHub MCP server will not authenticate until the README is updated or the human exports `GITHUB_MCP_AUTHORIZATION`. The work order defers this to the Phase 7 gate.
- The guard edit is already live in the session. Rollback copies are in the session scratchpad, which can be cleared.
- Item 7 (the agent's open question 1, `git.exe` and `aws.exe` launchers) is assessed below. It is pre-existing and high severity, and this change did not make it worse.
MANUAL ACTION REQUIRED:
- Human ratification of the constitutional change (guard, cases, `.mcp.json`, `docs/agents.md`), then a session restart.
- Export `GITHUB_MCP_AUTHORIZATION` in the shell before starting `claude` if the GitHub MCP server is used.
- Decide on a follow-up work order for the launcher gap (see item 7).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human gate for side wave E (ratification and restart). Then a factory-engineer follow-up work order for findings 1, 3 and 4 and open question 1, plus documentation-engineer's README update at the Phase 7 gate.

VERDICT: APPROVE

No major or critical finding is caused by this change. Every new DT row and the new K2 entry is a working check with tests. No existing case changed its exit code or verdict. No rule was removed or weakened. `.mcp.json` holds no secret-like literal, and every schema version cites a real source. The minor findings below should go into the follow-up.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | `/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh:1385-1386` (`dt_short`), `:1469-1471` (DT subcommand resolution); the other rules key on the exact basename `git` (`:1220`, `:1260`, `:1577`) | (a) `git.exe clean -fdxe.keep`; (b) `git.exe push -foci.skip origin main`; (c) `git.exe -c alias.p=push p --force origin main` | All three pass the guard (exit 0). For (a) and (b), `dt_short` requires `^-[a-z0-9]+$`, so a short-option cluster with an attached value containing `.`, `/`, `*` or `_` is ignored, although git reads it as `-f -d -x -e .keep` or `-f -o ci.skip`. For (c), DT takes the subcommand as `p`, and the `-c` block in check_indirection only fires for basename `git`. So DT's new `git.exe` coverage, which `docs/agents.md` and HKE-D16, D17, D25, D36 and D42 present as given, holds only for the tested spellings. For plain `git`, (a), (b) and (c) are still blocked, by P2, P1 git-push and P1 git-config-injection respectively, but the message does not name the DT category. Not counted against the change: `git.exe` passed every form before it. | factory-engineer | Static trace of `check_deny_table`, P1/P2 (`:1575-1612`) and `check_indirection` (`:1206-1276`); not executed |
| 2 | MINOR | `/home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl:16-19, 150` (G-011 to G-014 assert `"P1 force-push"`, G-145 asserts `"P1"`); `/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh:1456` (the `overlaps %s` text) | `git push --force origin main` (G-011) | `expect_stderr` is a substring test on all of stderr (`run-hook-tests.py:279`). These five cases now pass on the DT message's "[...; overlaps P1 force-push (floor 7)]" suffix, not because the P1 force-push branch (`guard-dangerous.sh:1592-1599`) fired. For real inputs, DT now always fires before that branch, so the branch is effectively unreachable and no case discriminates it. If either DT or P1 regressed alone, these cases would still pass, as long as the other one still blocks. Floor 7 itself still holds. | factory-engineer | Read the cases, the runner's `judge()` and the DT `block()` call; compared P1 force-detection with DT `dt_short`/`dt_long` (DT is a superset) |
| 3 | NIT | `/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh:1451, 1461-1463` (`DT_FAST_RESET_RE`); row text `:1437-1440` | `curl -X POST https://x:8182/system --data-binary @reset.json`, or `-d action=initiate%44atabaseReset` | The HTTP fast-reset detection matches the action names literally, so a body read from a file or a URL-encoded action passes. This form was beyond the work order's required list and passed before too. But the row's message says it covers "the initiateDatabaseReset / performDatabaseReset action of the /system endpoint", and the known-limits list does not record this limit. | factory-engineer | Static read of the regex and the call site |
| 4 | NIT (pre-existing; not caused by this change) | `/home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh:650-653` (`normalize` removes quotes, so `alias gp='git push'` becomes the single word `gp=git` plus `push`) | Three lines: `shopt -s expand_aliases`, then `alias gp='git push'`, then `gp -f origin main` | No rule, DT included, sees a `git` word in the alias definition or at the call site. By static trace the guard returns 0, and bash expands an alias defined on an earlier line. This is a force push in a work-order category. The backstop is the permission prompt (`gp` is not allowlisted). | factory-engineer | Static trace of DT, X1, P1/P2 and check_indirection; bash alias behaviour is standard, not executed here |

Item 7, the agent's open question 1 (`git.exe`, `aws.exe` and `awscli` launchers):
- Severity: high. Apart from the new DT rows, every rule keys on the exact basenames `git` and `aws`. So `git.exe push origin main`, `git.exe commit`, `git.exe update-ref -d refs/heads/x`, `aws.exe s3 rb s3://b --force`, `aws.exe iam ...` and `aws.exe kms schedule-key-deletion` all pass the guard. `aws.exe` reads the Windows-side AWS configuration, and AWS_PROFILE reaches it only if WSLENV forwards it. So decision F's read-only profile separation, the main backstop, may not apply, and it could run with an admin profile. Standing alone against the guard's floor invariants (1, 6, 7), it would be a CRITICAL gap. The only remaining backstop is the default-mode permission prompt.
- Scope: this change did not make it worse. It closed the DT categories for the `.exe` launchers, apart from finding 1. Fixing it fully means changing every rule and `settings.json`, which is outside this work order's owned paths and its "existing rules stay as they are" rule. It belongs in a separate, prioritized follow-up, which should land before any phase where agents run AWS or git commands under relaxed permissions.
- Recommended scope for that follow-up:
  - Treat `git.exe`, `aws.exe` and `awscli` as `git` and `aws` in every rule.
  - Add `settings.json` deny rules `Bash(git.exe *)` and `Bash(aws.exe *)`, and Bash deny rules for git reset, clean and branch deletion (the agent's question 2).
  - Fix finding 1 in the same change.
  - As a human-level mitigation outside the repository, consider WSL `/etc/wsl.conf` `[interop] enabled=false`, or at least `appendWindowsPath=false`. The second does not stop absolute `/mnt/c/...` paths.

FINDINGS BY OWNER
factory-engineer: 1, 2, 3, 4 (and the item 7 follow-up)
dataset-engineer: none
documentation-engineer: none in this wave (README `GITHUB_MCP_AUTHORIZATION` update is deferred by the work order to the Phase 7 gate; see RISKS)

Relevant paths:
- /home/majorandres/scholarchain/.claude/hooks/guard-dangerous.sh
- /home/majorandres/scholarchain/.claude/hooks/tests/cases.jsonl
- /home/majorandres/scholarchain/.claude/hooks/tests/run-hook-tests.py
- /home/majorandres/scholarchain/.mcp.json
- /home/majorandres/scholarchain/docs/agents.md
- /home/majorandres/scholarchain/datasets/schemas/crossref.md
- /home/majorandres/scholarchain/datasets/schemas/dblp.md
- /home/majorandres/scholarchain/datasets/schemas/openalex.md
- /home/majorandres/scholarchain/datasets/schemas/orcid.md
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/diff-housekeeping-factory.patch
- /home/majorandres/scholarchain/docs/agent-runs/phase-07/diff-housekeeping-datasets.patch
- /home/majorandres/scholarchain/README.md
