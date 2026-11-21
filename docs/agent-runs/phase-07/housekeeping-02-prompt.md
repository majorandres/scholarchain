# Phase 07 — Side wave E, follow-up 02 (factory-engineer, documentation-engineer)

Side wave E is ratified (`phase-08/decisions.md` V-H4). This follow-up closes its review findings and the launcher gap. **Run no sbt command.** The human runs Phase 8 wave 3 in a separate shell at the same time.

## Part 1: factory-engineer (constitutional; the human ratifies)
Owned paths: `.claude/hooks/**`, `.claude/settings.json`, and `docs/agents.md` only if a sentence there must change.

1. **HK-7: close the launcher gap by denying the launchers outright.** Agents have no reason to use them.
   - **The guard:** a DT row blocks any command whose program is `git.exe`, `aws.exe`, or `python`/`python3` with `-m awscli`. It matches after the guard's usual normalisation: paths such as `/mnt/c/.../aws.exe`, `env` prefixes, and `bash -c` text where the guard already inspects it. The message names the category "Windows or module launcher".
   - **`settings.json`:** add deny rules `Bash(git.exe *)`, `Bash(*git.exe *)`, `Bash(aws.exe *)`, `Bash(*aws.exe *)` and `Bash(*-m awscli*)`.
   - **Effect:** this also removes HK-1, the `git.exe` option clusters.
2. **HK-2.** Make the P1 force-push cases check the P1 message text again, so P1 is discriminated. If DT now blocks first, assert the DT row and add one direct test of the P1 function.
3. **HK-3 and HK-4: known limits, no new matcher.** Add them to the guard's known-limits list:
   - the literal HTTP fast-reset match;
   - an alias defined on an earlier line.
4. **Tests.**
   - **New cases:** one blocked and one allowed neighbour for each new rule. Allowed neighbours include `git status`, `aws --version` under the read-only profile, and `python3 -m pip --version`.
   - **Run:** `python3 .claude/hooks/tests/run-hook-tests.py` and `bash .claude/hooks/validate-agent-files.sh`. Report the totals.
5. **Report:** `agent-report-factory-engineer-housekeeping-02.md`, with the diffs. Commit nothing.

## Part 2: documentation-engineer (`README.md` only)
1. The three optional minor findings of `review-report-readme-3.md` (lines 121 and 154).
2. `README.md:330`: the GitHub MCP variable is now `GITHUB_MCP_AUTHORIZATION`. Its value is the whole header, `Bearer <token>`. Name the variable only, never a value.
3. Wherever the README describes the loader's S3 outputs, its manifest is `loader-run-manifest.json` (Phase 7 G1/repair-01).
4. Mention the hook-case count nowhere. Keep the `TOTAL … FAIL 0` format.

Rerun the README checks of `readme-repair-02-prompt.md` (paths, the table-render check, the grep for wording). Report: `agent-report-documentation-engineer-readme-repair-03.md`.

## Then
code-reviewer reviews both parts, read-only, and saves `review-report-housekeeping-02.md`. Standing rule: APPROVE, or minor findings only, means stop at the human gate. A major finding gets one repair round by its owner. Commit nothing.
