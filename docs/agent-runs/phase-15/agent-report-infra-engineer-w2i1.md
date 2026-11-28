STATUS: COMPLETE (W2-I1 done; W2-I2 not applicable; one validation gap, noted under RISKS)
OWNER: infra-engineer
WORK ORDER: Phase 15 window-2 prep W2-I1 (plugin cache; unset SC_PRECHECK_LIB_OVERRIDE) and W2-I2 (ECS run-task guard), in the main checkout
FILES CREATED: none in the repository. Scratch file /tmp/claude-1001/override-check.sh.
FILES MODIFIED:
- /home/majorandres/scholarchain/scripts/tests/run-terraform-tests.sh
  - Lines 10-11: header note. The first run needs the provider registry. Later runs are offline from TF_PLUGIN_CACHE_DIR.
  - Lines ~19-24, after the trap: `TF_PLUGIN_CACHE_DIR` defaults to `${XDG_CACHE_HOME:-${HOME}/.cache}/scholarchain/terraform-plugin-cache`. The script runs `mkdir -p` on it and exports it. A comment explains why.
- /home/majorandres/scholarchain/scripts/check.sh
  - Header lines ~31-33: the prerequisite note now says the registry is needed only until the AWS provider is in the plugin cache. The cache is kept by run-terraform-tests.sh in TF_PLUGIN_CACHE_DIR. The in-place root init keeps its own git-ignored .terraform/.
  - Line ~129, immediately before gate 2 runs test-cleanup-emr-precheck.sh: `unset SC_PRECHECK_LIB_OVERRIDE # the gate must test the real library, never an inherited override`.
COMMANDS RUN: grep over scripts/; bash -n; shellcheck -x; the override scratch script; test-cleanup-emr-precheck.sh (twice, once with an override set); run-terraform-tests.sh twice; du and ls on the cache; git status --short. No AWS, no sbt, no check.sh, no commits.
TEST RESULTS:
- `bash -n` and `shellcheck -x` on both changed scripts: clean (LINT-OK).
- test-cleanup-emr-precheck.sh run normally: SUMMARY: 16 passed, 0 failed (0.6 s).
- With `SC_PRECHECK_LIB_OVERRIDE=/nonexistent/x.sh` and no unset: "1 passed, 15 failed". So the override does break the gate without the unset.
- Scratch script /tmp/claude-1001/override-check.sh mirrors check.sh's two lines. It exports a bogus override, unsets it, then runs the test. Result: 16 passed, 0 failed, exit 0. The override is ignored.
- run-terraform-tests.sh run 1: all suites pass, "RESULT: PASS terraform tests", real 37.4 s. Run 2: same result, real 32.8 s.
- Cache contents after the runs: 775 MB at ~/.cache/scholarchain/terraform-plugin-cache/registry.terraform.io/hashicorp/aws/6.74.0.
VALIDATION RESULTS: As above. The cache was created and populated, so Terraform installed the provider through it. I could not show a run-2 speedup or a no-download line. The script sends `init` output to /dev/null, and the cache was probably already warm before run 1, since the timings are about equal (37 s and 33 s). The remaining time is probably `terraform test` and mock-provider load, not download. My direct `terraform init` timing check was blocked by the guard (W4: `$w/emr` as a shell write target). I did not work around it. Cache use is therefore evidenced only by the populated cache directory, not by a measured download difference.
ASSUMPTIONS: A single cached provider version (6.74.0) matches both the module's constraint and the root's committed lock file. Both suites passed, which supports this.
RISKS: The cache grows by one provider version per bump and is never pruned (775 MB now). It lives outside the repository. If the root's committed lock file carries only `h1` hashes, Terraform may still fetch the provider into the root's .terraform/. I did not observe this.
MANUAL ACTION REQUIRED: none. Optional: the human can run `TF_LOG=INFO` or a manual `terraform init` with output visible to confirm there is no download. documentation-engineer owns the README.md line 414 update (finding 4).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. The only block was my own optional timing command (guard class W4, unresolvable-shell-write). It is not a blocker for the work order.
NEXT GATE: code-reviewer review of the two script diffs. The full scripts/check.sh run waits until sbt is free.

W2-I2 (ECS run-task guard): no script under scripts/** calls `aws ecs run-task`. `grep -rn run-task scripts` found nothing. No change was made. The runners under experiments/** are experiment-engineer's.

Plan summary: plan not run. This change touches scripts only, and there is no Terraform change.
Environment variables (names only): TF_PLUGIN_CACHE_DIR, XDG_CACHE_HOME, HOME, SC_PRECHECK_LIB_OVERRIDE
Human approval points: none for these script changes. They are not security-relevant under docs/agents.md.
