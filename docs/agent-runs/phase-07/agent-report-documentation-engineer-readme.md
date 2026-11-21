# Phase 07 side wave D: documentation-engineer report (README)

Saved verbatim by the orchestrator from the subagent's final report.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: docs/agent-runs/phase-07/readme-prompt.md (Phase 07 side wave D: the root README)

FILES CREATED:
- /home/majorandres/scholarchain/README.md (the only file I changed; created with Write)

FILES MODIFIED: none

COMMANDS RUN (all observed; no sbt, no network, no AWS call except local `aws --version`, no commit):
- Read-only inspection: ls, cat, sed, head, grep, `git rev-parse --verify`, `git log --oneline -1`, `git cat-file -t`, `git diff --stat`, `git --version`.
- Version commands: `java -version`, `python3 --version`, `terraform version`, `aws --version`, `uv --version`, `shellcheck --version`, `git --version`, `which uvx sbt docker`.
- Validation: `.claude/hooks/validate-agent-files.sh`, `python3 -I .claude/hooks/tests/run-hook-tests.py` (full run, then `-k G-015 --stderr -v`, then `-k P1 -v`).
- Extra local checks (replayed): `terraform fmt -check -recursive -no-color` in infra/terraform, `bash -n scripts/plan.sh scripts/cleanup.sh scripts/emulator-check.sh`, `python3 -B datasets/scripts/validate_manifest.py`.
- Verification pipelines listed under VALIDATION RESULTS.

TEST RESULTS: no sbt tests were run, by order. Hook tests: TOTAL 519 PASS 519 FAIL 0 OPEN 0 STALE 0, exit 0.

VALIDATION RESULTS (the order's "Verification" section):
1. Repository paths in README. I extracted every backticked path with `grep -oP '\x60[^\x60 ]+\x60' README.md | tr -d '\140' | grep -xE ... | sort -u` (82 candidates) and ran `xargs -r -a <list> ls -d`. Results:
   - Reported missing, all expected:
     - Bare file names that the README gives relative to a directory: `agent-report.md`, `commit.txt`, `decisions.md`, `human-gate.md`, `prompt.md`, `repair-0{1,2}-prompt.md`, `test-report.md`, `guard-dangerous.sh`, `validate-agent-files.sh`, `plan.sh`, `cleanup.sh`, `emulator-check.sh`, and `phase-12/human-gate.md`. I then ran `ls -d` on the full paths: all exist except `test-report.md`. It is named only as a possible file in `docs/agent-runs/README.md`, and no phase has one.
     - Owned paths that do not exist yet: `compose.yaml` and `docs/incidents/` (listed only as owned paths).
     - Scripts that `CLAUDE.md` lists for later phases: `scripts/check.sh`, `deploy.sh`, `rollback.sh`, `smoke-test.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh`, `archive-evidence.sh`. The README states in section 1 that these do not exist.
   - Every other path exists.
2. Catalog: `grep -oP '^\| \x60[a-z-]+\x60 \(' README.md | ... | sort` gave 18 rows. `ls .claude/agents | grep -oP '^[a-z-]+(?=\.md)' | sort | diff - rows.txt` printed SAME_SET.
3. Step 6 commands replayed exactly as written in the README:
   - `.claude/hooks/validate-agent-files.sh` printed `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 519)`, exit 0.
   - `python3 -I .claude/hooks/tests/run-hook-tests.py` printed `TOTAL 519  PASS 519  FAIL 0  OPEN 0  STALE 0`, exit 0.
   - `python3 -I .claude/hooks/tests/run-hook-tests.py -k G-015 --stderr -v` printed `PASS  G-015  guard  exp=2  got=2  P1  git push plain (agents never push)`, then the block message (class P1 git-push, "agents never push; the human publishes each accepted phase"). The hook exit code is 2. The README quotes this output verbatim.
4. Version commands (section 6 table). The observed values are:
   - OpenJDK 17.0.21.1
   - Terraform v1.17.1
   - aws-cli/2.39.3
   - Python 3.10.12
   - uv 0.13.6
   - shellcheck 0.8.0
   - git 2.34.1
   They match the table.
5. `grep -nE '\b(10|20|100) ?/ ?(10|20|100)\b|full (marks|credit|points)' README.md` printed nothing (exit 1). A wider search for "grader", "judge", "marks", "points", "credit" and an email or 12-digit-number search turned up only the `@1.6.0`-style package version pins in the MCP table, which are not email addresses.
6. Bounded exercise facts. `git rev-parse --verify` confirmed that base `efdf605a00c6b9b7c81c802585fc5e1d8a949bde` (phase-01 commit.txt) and accepted `06dbb2c87eee785704a0cd683deb251a5e80c355` (phase-02 commit.txt) both resolve to commits. `git diff --stat <base> <accepted> -- . ':!docs/agent-runs'` printed:
   - .gitignore 49
   - .scalafmt.conf 28
   - build.sbt 297
   - project/Dependencies.scala 56
   - project/build.properties 1
   - project/docker/Dockerfile 14
   - project/plugins.sbt 6
   - 7 files changed, 451 insertions(+)
   The README includes this output.

Phase chosen for the exercise: Phase 02 (build skeleton).
- Why: its accepted diff has 7 build files and no application source, one build agent does the work plus code-reviewer, and it needs no cloud or key.
- Its gate records that `sbt check` passes vacuously, since no tests exist yet.
- Caveat written into the README: `docs/agent-runs/phase-02/` is absent at the base commit, so the work order is read with `git show 06dbb2c8...:docs/agent-runs/phase-02/prompt.md`. The accepted result also needs `decisions.md` and the two repair prompts.

Replayed commands (observed): the hook runner (full, `-k G-015`, `-k P1`), validate-agent-files.sh, the version commands above, `terraform fmt -check` (exit 0), `bash -n` on the three scripts (exit 0), `validate_manifest.py` (`OK: manifest valid. datasets=4 samples=5 ...`, exit 0), and the git commands above.

Not replayed (labelled in the README with their evidence):
- Every `sbt` command (forbidden by order). The README cites the `check` alias and `markTestRun` in build.sbt, and each phase gate, e.g. Phase 06 "sbt check exit 0 in 868 s".
- `claude --version` and `claude`. The guard blocked it (class X1 nested-agent-session). The README records 2.1.316 from phase-01/toolchain-versions.txt and the human-gate files, marked "Recorded".
- `/memory`, `/agents`, `/hooks`, `/mcp` and `claude mcp list` (step 5 and section 7).
- `aws sts get-caller-identity --profile scholarchain-ro` (network).
- `docker --version` printed nothing usable, so Docker is marked "not verified".
- The full replay-02 exercise (it needs a fresh Claude Code session).

Link check: I ran no link-checker tool. The README has no external URLs apart from the `.mcp.json` hosted endpoint, which I did not put in as a link. Internal links are the section anchors in the contents list, which match the `##` headings, and backticked repository paths, which I checked above.

ASSUMPTIONS (claims not sourced from a file I read in this task or a command I ran):
- The in-session views `/memory`, `/agents`, `/hooks`, `/mcp` and `claude mcp list` behave as described. This is general Claude Code knowledge, and the README marks them "not replayed".
- "A first-time approval of project MCP servers is stored in `.claude/settings.local.json`" is from docs/agents.md, not observed.
- The illustrative example instructions in the catalog (dependency-updater, rag, service, test, deploy, incident, experiment, documentation) are marked "illustrative" in the README. No archived work order uses them. Domain-engineer uses the same archived Phase 03 sentence that names both dataset-engineer and domain-engineer.
- The per-agent "deterministic verification" commands for the module owners (`sbt check`, `sbt hadoop/test`, `sbt sparkAnalytics/test`, `sbt integrationTests/test`) come from the agent files' Bash fences and docs/agents.md gates. `sbt integrationTests/test` is inferred from the sbt project name, and I did not run it.
- The Python minimum is stated as "none recorded".
- VOYAGE_API_KEY: the only repository reference is in infra/terraform/modules/runtime_compute/variables.tf, and no source reads it. The README says so.

RISKS:
- sbt.version in project/build.properties reads `1.13.1`. I copied it as the pin. Phase 02 decision O mentions an sbt 2.0.12 launcher. Please have build-engineer or the human confirm that pin is intended.
- build.sbt changed while I worked (another session added the `storageAwsIt` alias and the AwsIntegration tag). The README cites the alias names, not line numbers, so it should stay valid, but section 2 text should be rechecked if build.sbt changes further.
- The hook case count (519) will drift as hook cases are added.
- The phase-status table lists only phases with a recorded human decision (00 to 06 and 12). Phase 07 and later are described as in progress.

MANUAL ACTION REQUIRED:
- The orchestrator archives the verification output above under docs/agent-runs/phase-07/logs/readme-* (I could not write there).
- Run code-reviewer, read-only, on README.md against the order and spec lines 800 to 838, and save the verdict as review-report-readme.md.
- Optionally, a human runs `claude --version` and `claude mcp list` and confirms the "Recorded" and "not replayed" entries.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. For the record, the guard blocked three of my commands: `claude --version` (X1 nested-agent-session), `git tag` (P2 git-mutation), and shell loops or variable assignments that its lexical filter read as indirect execution. I did not work around them. I rephrased the read-only checks without variables or loops, and recorded `claude --version` as "Recorded, not re-run".

NEXT GATE: code-reviewer review of README.md (read-only), then the human gate for side wave D. Commit nothing.
```
