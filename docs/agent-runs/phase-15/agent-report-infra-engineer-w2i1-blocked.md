STATUS: BLOCKED-ON
OWNER: infra-engineer
WORK ORDER: Phase 15 window-2 prep W2-I1 (review-report-w1k1-r2.md findings 1 and 3: offline provider reuse in scripts/tests/run-terraform-tests.sh, and SC_PRECHECK_LIB_OVERRIDE in scripts/check.sh gate 2)
FILES CREATED: none
FILES MODIFIED: none. All four Edit calls were blocked, so the worktree is unchanged.
COMMANDS RUN:
- Read of scripts/tests/run-terraform-tests.sh and two ranges of scripts/check.sh.
- One grep and `git rev-parse` over scripts and README.md.
- One read-only Bash call (sed, ls -a, grep of .gitignore). The first Bash call of this kind was blocked by the guard as K2 env-dump, because I had added an `env | grep` to it. That was my error, and I dropped the `env` call on the retry.
- No terraform, no AWS, no sbt.
TEST RESULTS: not run. There was no change to test.
VALIDATION RESULTS: bash -n, shellcheck, the two terraform runs and the override test were not run, because the edits were blocked. Nothing is verified.
ASSUMPTIONS: none beyond the design below.
RISKS: none introduced. The tree is untouched.
MANUAL ACTION REQUIRED: the orchestrator or human must resolve the path-fence block below, then rerun me. Alternatively, the orchestrator can apply the prepared design below through an agent whose fence matches.
BLOCKED-ON OWNER: factory-engineer. The guard reports a path-map or fence problem, and the fix is a guard change or ratified fence amendment. Ownership itself is not ambiguous: scripts/** is infra-engineer's in docs/agents.md.
BLOCKED-ON EVIDENCE: the guard blocked Edit on /home/majorandres/scholarchain/.claude/worktrees/agent-acbf760dde90162e6/scripts/tests/run-terraform-tests.sh and on .../scripts/check.sh. Message: "Class: W1 path-fence (infra-engineer). Why: the path is outside infra-engineer's owned paths in docs/agents.md". My hypothesis is that the fence resolves worktree paths under `.claude/worktrees/...` against the `.claude/**` rows instead of `scripts/**`. I did not verify this and did not work around the block. Note the other worktree cases may share it, so the isolation setup can never edit scripts/**.
NEXT GATE: after the fence is fixed (or the orchestrator confirms the worktree path scheme is intended), rerun W2-I1.

Worktree path: /home/majorandres/scholarchain/.claude/worktrees/agent-acbf760dde90162e6
Branch: worktree-agent-acbf760dde90162e6 (base fbe11ac9839ee1d4b550376fa1e38c8ee6eb3539)
git diff --stat: empty (no changes)

Prepared design (not applied)
- Finding 1, scripts/tests/run-terraform-tests.sh: after the `trap` line, if TF_PLUGIN_CACHE_DIR is unset, set it to `${XDG_CACHE_HOME:-${HOME}/.cache}/scholarchain/terraform-plugin-cache`, `mkdir -p` it and `export TF_PLUGIN_CACHE_DIR`. The copy of the module and the `rm -rf .terraform` stay. The scratch `init -backend=false` then installs from the cache, so only the first run needs registry access; works with or without a module lock file; nothing untracked lands in the repo. Header line: the first run needs network access to the provider registry, later runs are offline. Not yet checked: whether Terraform uses the cached provider when the root's committed `.terraform.lock.hcl` carries only `h1` hashes (run the script twice).
- Finding 1, scripts/check.sh header lines 31-32: replace "network access to the provider registry for `init -backend=false` the first time" with the real need (registry only until the AWS provider is in the plugin cache; the in-place root init keeps its own git-ignored .terraform/).
- Finding 3, scripts/check.sh: `unset SC_PRECHECK_LIB_OVERRIDE` with a one-line comment immediately before `bash scripts/tests/test-cleanup-emr-precheck.sh || gate_fail 2 ...` (currently line 127).
- Validation once unblocked: bash -n and shellcheck -x on both scripts; run-terraform-tests.sh twice (second run timed and checked for a provider download); the override check through a small scratch script mirroring check.sh's two lines (the guard blocks `bash -c`).

README.md line 414 (documentation-engineer, finding 4), which should change: the scripts/check.sh row should add that gate 2 also runs the offline shell tests (scripts/tests/test-cleanup-emr-precheck.sh and experiments/tests/*.sh), gate 3 also runs the offline `terraform test` suites (scripts/tests/run-terraform-tests.sh), the registry-access note (first run only, via the plugin cache once the fix lands), and TF_PLUGIN_CACHE_DIR and XDG_CACHE_HOME in the environment column.

Environment variables (names only): TF_PLUGIN_CACHE_DIR, XDG_CACHE_HOME, HOME, SC_PRECHECK_LIB_OVERRIDE
Human approval points: none for the script change itself. The path-fence resolution needs factory-engineer, ratified by the human.

---
Orchestrator notes (not part of the agent's report; formatting condensed, text unchanged):
- Confirmed cause: Agent isolation "worktree" creates worktrees at <repo>/.claude/worktrees/agent-<id> (excluded from
  git by .git/info/exclude:11, so the main tree stays clean); the guard's path fences resolve those paths under the
  `.claude/**` rows (factory-engineer), so no non-factory agent can edit inside a worktree. The empty worktree was
  auto-removed.
- Decision needed from the human (rule W1-P vs this block): see decisions.md "Worktree block".
