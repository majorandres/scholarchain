# Phase 07 side wave D, repair 01: documentation-engineer report (README)

Saved verbatim by the orchestrator from the subagent's final report.

````text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: docs/agent-runs/phase-07/readme-repair-01-prompt.md (Phase 07 side wave D, repair 01), building on readme-prompt.md. Fixes findings 1 to 13 and the two "Also" items in README.md.
FILES CREATED: none in the repository. One scratch checker script outside the repo: /tmp/claude-1001/-home-majorandres-scholarchain/25aea9ec-89a7-4d4f-944e-72c79f034016/scratchpad/chk.py
FILES MODIFIED: /home/majorandres/scholarchain/README.md
COMMANDS RUN: git ls-files (several paths); ls, cat, sed, grep, awk (read-only); git status --short --untracked-files=all; .claude/hooks/validate-agent-files.sh; python3 -I .claude/hooks/tests/run-hook-tests.py (full, and -k G-015 --stderr -v); python3 -I chk.py forward and reverse; grep for the heading, 12-digit numbers, phase-08/09 and the grade-wording pattern. No sbt, no network, no AWS, no commit.
TEST RESULTS: No sbt run, by order. Hook tests: TOTAL 519 PASS 519 FAIL 0 OPEN 0 STALE 0, exit 0.
VALIDATION RESULTS: see "Replayed commands" and "Link check" below.
ASSUMPTIONS:
- The README is meant to be committed with an accepted Phase 07 (DR1). The README says so in section 1 (line 37 area).
- The "Source state" note (line 35, new) says that modules/storage, modules/rag and modules/services hold only gitignored `target/` (observed with `ls -A`, and `git ls-files` returns nothing). The path check found these three directories existing but with no tracked file, which is why I added the note. This is not one of the 13 findings, but it keeps the module table honest.
- The Phase 02 claim "the last review report is APPROVE" is carried over from the first round and was not re-read this round. The reviewer accepted it.
- The README carries Terraform's `init -backend=false` as the order requires. I did not replay `terraform`.
- The current Claude Code client version is NOT given. readme-versions.log contains no Claude Code line, and an agent session cannot run `claude` (see RISKS). The README says no current version was observed.
- The version-record text still uses "Claude Code 2.1.259 / 2.1.316" only as recorded in the named files.
RISKS:
- Guard false blocks, not worked around: three greps were blocked because the quoted pattern contained the word "Claude" (class X1 nested-agent-session) or a `|` followed by words (class X1 pipe-to-shell). I reran the checks with plainer patterns. The block text is quoted in the third line of the "Not replayed" notes below.
- Spec line citation: I read the spec checkout (path not put in the README) and confirmed line 1497 is the Phase 9 work-order line under "## Phase 9: implement the runtime collaboration-analysis agents". The README cites the section name only, with upstream `0x1DOCD00D/ScholarChain` at `a139f4a`.
- The README's section numbers: the required heading has no number, so the "Reproducing the agentic workflow" heading (line 149) is the fourth item of the contents list, and the README says so in one sentence.
- The README still describes the working-tree Phase 07 build (DR1).
MANUAL ACTION REQUIRED: Orchestrator archives this report and the logs. Re-review by code-reviewer (review-report-readme-2.md). The human commits the README only with an accepted Phase 07, or after relabelling the Phase 07 lines. Housekeeping E2 must update the `GITHUB_PERSONAL_ACCESS_TOKEN` name in the README when it renames it (kept as is, per the order).
BLOCKED-ON OWNER: none. The stop hook did not block me before this report; if it blocks at stop because of the other session's source changes, that is expected and I did not run sbt or touch the marker.
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of README.md, then the human gate for side wave D.

## Per-finding changes (README line numbers as of the final file)

1. Replay diff (line 262 to 271). The comparison step now says that agents never commit, new files are untracked and `git diff` cannot see them. It gives `git add -N .` (intent-to-add, stages nothing, commits nothing) in the replay branch, then `git diff --stat efdf605a… -- . ':!docs/agent-runs'`, then `git status --short --untracked-files=all` as the cross-check. The first diff (accepted change) stays replayed with its observed output. The `git add -N`, second diff and status commands are labelled not replayed.
2. Claude Code sign-in. New step 3 (line 157) "Sign in to Claude Code": needs a login with access to `claude-opus-5-5`, `claude-sonnet-5-5`, `claude-haiku-5-5`; either a subscription login or `ANTHROPIC_API_KEY`; check with `claude` then `/status` (not replayed); `ANTHROPIC_API_KEY` is not needed for the build or tests, and for the exercise only when no subscription login is used. Also changed: section 2 intro (line 62), prerequisites table rows for Docker and Claude Code (lines 73 and 74), the section 5 intro (line 217 area), the section 7 intro, the `ANTHROPIC_API_KEY` row, and a `claude` row in the Local executables table with its version command and the `/status` check.
3. Cloud state (line 58). Replaced "There is no AWS run, no deployed stack" with: the human applied only the Terraform bootstrap stack on 2026-11-19 with the admin profile; one S3 state bucket named by the pattern `scholarchain-tfstate-<account-id>`, 7 resources added, 0 changed, 0 destroyed, `prevent_destroy`; no other resource applied; no pipeline has run on AWS. Sources: `docs/agent-runs/phase-12/human-gate.md` ("What was applied"), and the pattern from `infra/terraform/bootstrap/main.tf:24` (`state_bucket_name = "${var.project}-tfstate-${data.aws_caller_identity.current.account_id}"`) and `infra/terraform/README.md:48` (`scholarchain-tfstate-<account id>`). No account ID or 12-digit number appears.
4. Expected report fields (catalog lines 124 to 141; explanation at line 114). All 18 rows now say "contract fields, then" plus the extra sections from each agent's own "Then add" text, with the agent file cited. factory-engineer lists the `Factory Engineer Report` block sections (read from `.claude/agents/factory-engineer.md`, which has no "Then add" line). code-reviewer cites `.claude/agents/code-reviewer.md`, gives the contract fields first (`COMMANDS RUN: none (no shell tool)`, `TEST RESULTS` labelled "reported, not observed"), then VERDICT, FINDINGS table and FINDINGS BY OWNER.
5. Heading (line 149) is exactly `## Reproducing the agentic workflow`. The contents link is `#reproducing-the-agentic-workflow`.
6. rag-engineer row (line 133). Replaced the "Illustrative" instruction with the spec's Phase 9 work-order line, "Use the rag-engineer agent to implement the runtime ScholarChain collaboration-analysis workflow.", cited as the course specification (upstream `0x1DOCD00D/ScholarChain` at `a139f4a`, `README.md`, section "Phase 9: implement the runtime collaboration-analysis agents"). The "How to read" paragraph (line 118) now covers that case. Line 52 no longer mentions phase-08 or phase-09: it says "Phases 8 to 11 and 13 to 17 have not run yet". The VOYAGE_API_KEY row lost its phase-08 reference and the unsourced "no application source reads it" claim.
7. DR1 (line 37 area, section 1): states the README describes the Phase 07 build as it stands (`--exclude-tags=Aws,AwsIntegration`, `storageAwsIt`, `SCHOLARCHAIN_AWS_IT`), is meant to be committed with an accepted Phase 07, and must be relabelled if Phase 07 is not accepted.
8. Versions (step 2, line 155; table row for Claude Code in section 6; per-phase note below the table). Read both tracked `toolchain-versions.txt` files. phase-00 records: a date, the JDK (17.0.20.1), an unlabelled `2.0.12` line, Terraform v1.17.1, the AWS CLI, `2.1.259 (Claude Code)`, git 2.34.1, Python 3.10.12. phase-01 records: a date, `2.1.316 (Claude Code)`, `uv 0.13.6`, an unlabelled `version: 0.8.0` line, the JDK, Terraform, the AWS CLI. It records no sbt, Python or git. The `human-gate.md` of phases 01 to 05 and 12 name 2.1.316 (line 6 of each); phase 06 names none. Only those two toolchain files are tracked at HEAD (`git ls-files`). No current client version was observed, and the README says so.
9. Citations. The override rule now cites `docs/agent-runs/phase-02/decisions.md`, line 3. Decision P is cited to `docs/agent-runs/phase-02/prompt.md` (line 55; in the per-phase note below the version table).
10. Docker. Prerequisites row, version table row ("not installed in the recorded environment", the shell reported `docker` could not be found in the WSL 2 distribution, exit 1, from readme-versions.log) and Local executables row all say it is needed only for `dockerBuildLocal`, which is Phase 13 work.
11. test-engineer remark. Removed the unsourced "because the phase had no application logic" statements (step 8, line 209, and the section 5 bullet at line 222). They now state only what the phase directory holds (three review reports, the last APPROVE; no test-engineer report).
12. Terraform. `terraform init -backend=false` now precedes `terraform validate` in the infra-engineer row. `terraform validate` appears nowhere else in the README (grep for "validate" shows only that row, the `validate-agent-files.sh` lines and the manifest check).
13. Repair work orders (step 7, line 207). Described by pattern: `repair-*.md` (including `repair-NN-prompt.md`), `part-*-repair*.md` (Phase 05) and phase-01's `repair-05*-prompt.md` (including `repair-05d-prompt.md`), plus `ls docs/agent-runs/phase-NN/`. I checked against the folders: phase-01 has `repair-01.md` to `repair-05-07.md`, `repair-05-decisions.md`, `repair-05d-prompt.md`, `repair-05-prompt.md`, `repair-06-prompt.md`, `repair-07-prompt.md`; phase-05 has `part-a-repair-prompt.md`, `part-a-repair-02-prompt.md`, `part-b-repair-01-prompt.md`; other phases have `repair-NN-prompt.md`.

Also:
- Hook-case count (step 6, line 185). Not hard-coded. It says `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases N)` and a runner line of the form `TOTAL N  PASS N  FAIL 0  OPEN 0  STALE 0`, "every case passes", and that the count is not recorded because it grows.
- GitHub MCP variable: `GITHUB_PERSONAL_ACCESS_TOKEN` kept unchanged.

## Replayed commands

1. `.claude/hooks/validate-agent-files.sh` -> `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)`, exit 0.
2. `python3 -I .claude/hooks/tests/run-hook-tests.py` -> last line `TOTAL 519  PASS 519  FAIL 0  OPEN 0  STALE 0`, exit 0.
3. `python3 -I .claude/hooks/tests/run-hook-tests.py -k G-015 --stderr -v` -> `PASS  G-015    guard  exp=2     got=2    P1   git push plain (agents never push)`, then the BLOCKED text (What: `git push origin main`, Class: P1 git-push, Why, Action, Do not retry...), totals `TOTAL 1 1 0 0 0`. This matches the README output block.
4. `python3 -I chk.py forward`, then `... reverse` (same checks in reverse order). Output pasted below.
5. `grep -n '^## Reproducing the agentic workflow$' README.md` -> `147`... in the final file it printed `147:## Reproducing the agentic workflow` before I inserted the Source-state paragraph; the checker rerun (reverse order) and the later grep both give a single match, now at line 149 (the first grep printed `147:`, the post-edit `grep -n -e "^## Reproducing"` printed `149:`).
6. `grep -nE '[0-9]{12}' README.md` -> no output (exit 1).
7. `grep -nE 'phase-0[89]' README.md` -> no output (exit 1).
8. `grep -nE '\b(10|20|100) ?/ ?(10|20|100)\b|full (marks|credit|points)' README.md` -> no output (exit 1).
9. `git status --short --untracked-files=all` -> 32 lines at the time; README.md is untracked (`git ls-files README.md` returns nothing).
10. `ls -A modules/rag modules/services modules/storage tests` -> the three module dirs contain only `target`; `tests` has adversarial, contracts, integration, target.

chk.py output, forward order (first lines):
```text
=== ORDER forward
PATHS candidates: 161 exist: 104 not at repo root: 57
```
The 57 "not at repo root" are all non-repository-path tokens or known absent items: slash commands (/agents, /clear, /deploy, /experiment, /healthz, /hooks, /incident, /mcp, /memory, /readyz, /rollback, /run-pipeline, /status), upstream name `0x1DOCD00D/ScholarChain`, filename patterns (`agent-report*.md`, `repair-*.md`, `part-*-repair*.md`, `review-report*.md`, `docs/agent-runs/phase-NN/...`), bare file names inside a directory already named in the text (`cleanup.sh`, `plan.sh`, `emulator-check.sh`, `guard-dangerous.sh`, `validate-agent-files.sh`, `commit.txt`, `human-gate.md`, `decisions.md`, `repair-01-prompt.md`, `repair-02-prompt.md`, `repair-05d-prompt.md`, `crossref/`, `orcid/`, `phase-12/human-gate.md`), owner-glob paths with no files yet (`.github/workflows/**`, `docs/incidents/**`, `experiments/**`, `load-tests/**`, `prompts/**`, `reports/**`, `reports/deployments/**`, `reports/`, `compose.yaml`), and the scripts the README states do not exist yet (`scripts/archive-evidence.sh`, `check.sh`, `deploy.sh`, `rollback.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh`, `smoke-test.sh`).
Remaining forward-order lines:
```text
CATALOG agent files: 18 rows: 18 identical: True
   (all 18 agents: model True tools True)
GRADE-WORDING grep matches: []
HEADING exact: [(147, '## Reproducing the agentic workflow')]
12-DIGIT numbers: []
phase-08/09 paths: []
DR2 cited agent-runs files: 18 not tracked and not phase-07: []
existing-but-untracked non-agent-run paths: ['.claude/.last-test-run', '.claude/settings.local.json', 'modules/rag', 'modules/services', 'modules/storage']
```
(The forward run was taken before the Source-state paragraph shifted the heading from line 147 to 149.) Reverse order, same values: DR2 cited files 18, none untracked outside phase-07; phase-08/09 paths []; 12-digit []; HEADING exact one hit; grade-wording []; CATALOG 18 rows identical True; PATHS 161 / 104 / 57.
The "existing-but-untracked" list is `.claude/.last-test-run` and `.claude/settings.local.json` (both documented as generated or local) and the three directories that hold only `target/` (covered by the new Source-state note).

## Not replayed
- `claude`, `claude --version`, `/status`, `/memory`, `/agents`, `/hooks`, `/mcp`, `claude mcp list`: an agent session cannot start Claude Code (guard class X1). Evidence: the three blocks quoted in RISKS, e.g. "Class: X1 nested-agent-session; Why: agents never start another Claude Code session". README labels them not replayed.
- `git add -N .`, the replay diff, `git status` cross-check in the exercise: need a replay branch.
- Every `sbt` command: forbidden by the order. Gate evidence is in each phase `human-gate.md`.
- `terraform init -backend=false`, `terraform validate`, `aws sts get-caller-identity --profile scholarchain-ro`: not run (no network or AWS). Terraform version facts come from readme-versions.log (observed in round one).
- The `docker` check: not installed (readme-versions.log, exit 1); not re-run this round.

## Link check
Contents anchors checked by reading: `#reproducing-the-agentic-workflow` now matches the heading at line 149; the other six anchors (`#1-what-scholarchain-is-and-where-the-project-stands`, `#2-build-and-test-from-a-fresh-clone`, `#3-agent-catalog`, `#5-a-bounded-reproduction-exercise`, `#6-version-record`, `#7-external-requirements`) match their headings, which I did not change. File links are code-formatted path citations, checked by chk.py: all cited `docs/agent-runs/phase-NN/<file>` paths (18) are tracked at HEAD or under phase-07, and no phase-08 or phase-09 path appears. No external URL is used.
````
