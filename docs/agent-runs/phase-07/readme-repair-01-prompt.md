# Phase 07 — Side wave D, repair 01 (documentation-engineer)

The review (`review-report-readme.md`) returned REQUEST_CHANGES with 13 findings. The human's decisions follow. documentation-engineer fixes all 13 in `README.md` only. Then code-reviewer re-reviews and saves `review-report-readme-2.md`. Every rule of `readme-prompt.md` still applies, including **run no sbt command**.

## Decisions
- **DR1. The README is committed together with the accepted Phase 7** (finding 7). It may describe the Phase 7 build (`--exclude-tags=Aws,AwsIntegration`, `storageAwsIt`, `SCHOLARCHAIN_AWS_IT`) as it stands. If Phase 7 is not accepted, the human relabels those lines before committing.
- **DR2. Cite only files that will be in Git when the README is committed.** Those are the files tracked at HEAD, plus `docs/agent-runs/phase-07/**`.
  - `phase-08/` and `phase-09/` are not committed yet. Do not cite them, and do not say whether their folders exist. Say that Phases 8 to 11 have not run yet.
  - For the rag-engineer row, quote the spec's own Phase 9 work-order line ("Use the rag-engineer agent to implement the runtime ScholarChain collaboration-analysis workflow."). Cite the spec section, and drop the "Illustrative" label for that row (finding 6).

## Fixes, by finding
1. **Replay diff.** New files are untracked, so `git diff` cannot see them. Before the comparison, the person runs `git add -N .` on the replay branch (intent-to-add: it stages nothing and commits nothing). Then `git diff --stat <base> -- . ':!docs/agent-runs'` lists the new files. Also give `git status --short --untracked-files=all` as a cross-check.
2. **Claude Code sign-in.**
   - **What to state:** every agent and the bounded exercise need Claude Code signed in, with access to the pinned models `claude-opus-5-5`, `claude-sonnet-5-5` and `claude-haiku-5-5`. Either a subscription login or `ANTHROPIC_API_KEY` works.
   - **How to check:** start `claude` and run `/status`.
   - **The key line:** `ANTHROPIC_API_KEY` is not needed for the build or the tests. For the exercise it is needed only when no subscription login is used.
   - **Tables:** add `claude` to the local-executables table, with its version command.
3. **Cloud state.**
   - **Replace** "There is no AWS run, no deployed stack" with the fact from `phase-12/human-gate.md`: the human applied only the Terraform bootstrap stack on 2026-11-19, which is one S3 state bucket with `prevent_destroy`. No other resource is applied, and no pipeline has run on AWS.
   - **Naming:** call the bucket by its pattern `scholarchain-tfstate-<account-id>`. **Never write the account ID.**
4. **Expected report fields.** For every row, list the contract fields from `docs/agents.md`, plus the extra sections that agent's own file requires (`grep -n "Then add" .claude/agents/*.md`). For code-reviewer, cite `.claude/agents/code-reviewer.md` and give its contract fields first.
5. **Heading.** The subsection heading is exactly `## Reproducing the agentic workflow`, with no number in front.
6. Covered by DR2.
7. Covered by DR1.
8. **Versions.**
   - **Claude Code:** give the version each phase record actually names, read from each `docs/agent-runs/phase-*/toolchain-versions.txt` that exists, or say that the record names none. Give the current client version from your version log.
   - **Phase 1 record:** don't say it lists sbt, Python or git, because it doesn't.
9. **Citations.** Correct the two citations: the override rule is in `phase-02/decisions.md:3`, and decision P is in `phase-02/prompt.md`.
10. **Docker.** Docker is not installed in the recorded environment, as the version log shows. It is needed only for `dockerBuildLocal`, which is Phase 13 work.
11. **The test-engineer remark.** Remove the unsourced statement about test-engineer, or quote a file that says it.
12. **Terraform.** Put `terraform init -backend=false` before `terraform validate` in the infra row and wherever else `validate` appears.
13. **Repair work orders.** Describe them by pattern (`repair-*.md`, `part-*-repair*.md`, and phase-01's `repair-05*-prompt.md`), or list them all. Check against the folders.

Also:
- **Hook-case count:** don't hard-code it. Say that all cases pass, and show the runner's `TOTAL … FAIL 0` line format. The housekeeping wave adds cases.
- **GitHub MCP variable:** keep its current name (`GITHUB_PERSONAL_ACCESS_TOKEN`). Housekeeping E2 renames it, and the README is updated then.

## Verification
Rerun every check from `readme-prompt.md`: the path script, the hook tests, the 18-row catalog, and the grep. Add these:
- `grep -n '^## Reproducing the agentic workflow$' README.md` prints one line;
- no 12-digit number appears in README.md;
- no path under `docs/agent-runs/phase-08/` or `phase-09/` appears in README.md.

## Stop hook
`verify-tests-ran.sh` will keep blocking while the Phase 7 session's source changes are newer than the test marker. That is expected. Do not run sbt and do not touch the marker. End once with STATUS: BLOCKED-ON, quoting the message, as before.

Stop at the human gate. Commit nothing.
