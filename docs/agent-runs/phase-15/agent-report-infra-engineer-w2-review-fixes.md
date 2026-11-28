STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 15 window-2 prep, W2-I repair (review-report-w2-prep.md findings 1 and 2), main checkout, scripts/** only.
FILES CREATED: none in the repository. Scratch scripts, outside the repo, in /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/: init-evidence.sh, mirror-check.sh.
FILES MODIFIED: /home/majorandres/scholarchain/scripts/tests/run-terraform-tests.sh, /home/majorandres/scholarchain/scripts/check.sh

Diff (line numbers in the new files; the working tree also carries earlier uncommitted W2 changes in these two files; only the lines below are this repair):
scripts/tests/run-terraform-tests.sh
- Header, lines 7-15: rewritten to state the real behaviour. The module's .terraform/ is not copied. No lock file is committed in the module today. The scratch init therefore sets TF_PLUGIN_CACHE_MAY_BREAK_DEPENDENCY_LOCK_FILE=true, for the scratch init only. The root has a committed lock file and uses the cache normally. The first run needs the registry, and later runs install from the cache.
- Lines 31-37 replace the old `cp -r` and `rm -rf .terraform` lines:
  mkdir "${work}/emr"
  tar -C <module> --exclude=./.terraform -cf - . | tar -C "${work}/emr" -xf -
  TF_PLUGIN_CACHE_MAY_BREAK_DEPENDENCY_LOCK_FILE=true terraform -chdir="${work}/emr" init -backend=false -input=false -no-color > /dev/null
  The variable is a prefix assignment on that one command, not exported, so the root init at lines ~40-41 is unaffected. The tar exclude leaves .terraform/ out; dotfiles such as a future lock file are still copied.
scripts/check.sh
- Lines 33-36: the prerequisites comment now says the scratch module copy may reuse the cache despite having no lock file, and that the in-place root init uses its committed lock file and its own git-ignored .terraform/.
- Line 132, new: `unset LOAD_CLIENT # likewise: load-tests/tests must test the repository's load-client.sh, not an inherited copy`, directly after the SC_PRECHECK_LIB_OVERRIDE unset (line 131) and before the gate 2 test loop.
- Finding 2, other override variables: grepped the shell tests in load-tests/tests, experiments/tests and scripts/tests/test-cleanup-emr-precheck.sh for `${VAR:-}` defaults, `*_OVERRIDE`, `*_CLIENT`, `*_LIB`, `*_BIN` and `*_SCRIPT`. The only override of this kind is LOAD_CLIENT (load-tests/tests/test-provider-limit-stop.sh:23). I did not look inside stub-query-server.py. STUB_DESCRIBE in experiments/tests/test-fixed-size.sh:28 is a default for a variable the test itself sets (lines 71, 110, 113); STUB_LOG, STUB_POLICY, STUB_RUNTASK and STUB_DESCTASKS are also set by the test. They are not overrides of the code under test, so no other unset was added.

COMMANDS RUN (all read-only or local): bash -n and shellcheck -x on both scripts; scripts/tests/run-terraform-tests.sh once (piped to tail); two scratch scripts (init-evidence.sh, mirror-check.sh); git diff and git status --short infra; grep and ls. My first scratch attempt used a heredoc in Bash; the guard blocked it (W4); I did not retry that form and wrote both scratch scripts with the Write tool.

TEST RESULTS:
- run-terraform-tests.sh passed in about 7 s: modules/emr 5 passed 0 failed; envs/course 4 passed 0 failed; "RESULT: PASS terraform tests". `git status --short infra` printed nothing.
- Control with a bogus inherited LOAD_CLIENT=/nonexistent/bogus-client.sh and no unset: "FAIL missing the client, the stub or the questions file" (the override takes effect without the fix).
- With the same bogus LOAD_CLIENT and the new unset mirrored from check.sh: "LOAD_CLIENT=<unset>" and test-provider-limit-stop.sh "passed 48, failed 0" against the repository's client.

VALIDATION RESULTS: bash -n and shellcheck -x clean on both scripts. Not run: scripts/check.sh as a whole, sbt. Cache reuse evidence (scratch copy built as in the script, same TF_PLUGIN_CACHE_DIR, TF_LOG=INFO): with the flag, `[WARN] plugin_cache_may_break_dependency_lock_file: Using global cache dir package for registry.terraform.io/hashicorp/aws v6.74.0 even though it doesn't match this configuration's dependency lock file`, `- Using hashicorp/aws v6.74.0 from the shared cache directory`, "Terraform has been successfully initialized!"; without the flag (control): `- Installing hashicorp/aws v6.74.0...`, `- Installed hashicorp/aws v6.74.0 (signed by HashiCorp)` (a registry download). The copy contained main.tf, outputs.tf, tests, variables.tf and no .terraform. Network not isolated: the flag run printed no Installing line and says it used the cache, consistent with no download but not a proof of offline operation.
ASSUMPTIONS: the plugin cache already held aws v6.74.0; tar is available on the host.
RISKS: with the flag, the scratch init is not pinned by a lock file; it uses whatever cached provider satisfies the module's required_providers constraint (mock-provider, plan-only test).
MANUAL ACTION REQUIRED: none. BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer re-check of findings 1 and 2; then storage-engineer's sbt run and the full scripts/check.sh.
Plan summary: plan not run; offline terraform test only; scripts only, no Terraform change.
Environment variables (names only): TF_PLUGIN_CACHE_DIR, TF_PLUGIN_CACHE_MAY_BREAK_DEPENDENCY_LOCK_FILE, XDG_CACHE_HOME, HOME, LOAD_CLIENT (now unset in check.sh gate 2), SC_PRECHECK_LIB_OVERRIDE
Human approval points: none for this change.
