STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 1 repair W1-K1 (runner part): fixed-size mode in emr-pipeline.sh step 2, plus the list-instance-groups finding.
FILES CREATED:
- /home/majorandres/scholarchain/experiments/tests/test-fixed-size.sh (offline test, stub aws on PATH, 18 cases)
FILES MODIFIED:
- /home/majorandres/scholarchain/experiments/runners/lib.sh: new functions at the end, `exp_emr_capacity_json` (line 258), `exp_emr_capacity` (271), `exp_check_fixed_size` (283).
- /home/majorandres/scholarchain/experiments/runners/emr-pipeline.sh:
  - Header lines 14-27: two modes documented, with a note on the describe-cluster source.
  - Lines 111-119: fixed-size branch (min == max).
  - `emr_snapshot` (lines ~138-141): now one call to `exp_emr_capacity`.
  - Line 180: `samplesWithoutInstanceGroups` added to cost-inputs.json.
  - The min < max policy path is unchanged (`elif`).
- /home/majorandres/scholarchain/experiments/manifests/exp-a-baseline.json, exp-b-scale-2core.json, exp-b-scale-4core.json: text only ("fixed size, no managed-scaling policy", replacing "pins the policy at N..N", "managed scaling pinned" and "cannot act because min = max"). Each metrics list gained `scaling-fixed-size-evidence.json`.
  - Limits, ceilings, caps and approvedCommit are untouched.
  - exp-a: the title now says "fixed at 2 core nodes".
COMMANDS RUN: bash experiments/tests/test-fixed-size.sh; python3 -B -I experiments/scripts/validate_manifests.py; jq empty on every manifest and the schema; bash -n and shellcheck -x on experiments/runners/*.sh, load-tests/*.sh and experiments/tests/*.sh; aws emr ... help (local help text only, no AWS call); grep; git diff and git status.
TEST RESULTS:
- test-fixed-size.sh: passed 18, failed 0. Refusal cases exit 2.
- Pass cases: {} policy with CORE 2/2; `{"ManagedScalingPolicy":null}` with CORE 2/2; CORE 4/4 with N=4.
- Refuse cases:
  - policy present
  - CORE 2 requested / 1 running
  - CORE 2/2 with N=4
  - TASK group (even 0/0)
  - instance fleets
  - no InstanceGroups key
  - describe-cluster failing (fail closed)
  - N=0
- Sampler cases: the running sum is 3 (MASTER + CORE) instead of 0, and a failed read shows readError with null groups.
- Source checks: neither runner file calls `emr list-instance-groups`, and the stub never saw it. The stub, like the real CLI, errors on that operation.
- Min < max check: this is only a grep. It confirms the policy path and `put-managed-scaling-policy` are still in the runner, and that the SET_SCALING refusal message exists. The old path itself was not executed.
- The "fails without the change" claim for the instance-group read follows from the stub rejecting list-instance-groups. I did not run the old code against it.
VALIDATION RESULTS:
- validate_manifests.py: PASS, 9 manifests valid.
- jq empty: all valid.
- bash -n and shellcheck -x: clean on all runners, load-tests and the new test.
- The runner's step 2 was not run end to end. `exp_init` refuses inside an agent session (CLAUDECODE), so I factored the logic into lib.sh and tested it with the stub. The runner's step-2 glue is therefore not exercised: the `[[ == ]]` branch, the SET_SCALING refusal, and `exit $?` after sc_refuse inside `$(...)`.
ASSUMPTIONS:
- get-managed-scaling-policy for a cluster with no policy: I could not establish this from the aws-docs source, because it is unavailable to me. I recall the Terraform AWS provider treating a nil ManagedScalingPolicy in the response as "no policy", which implies an empty `{}` response and no error.
  - The code accepts both `{}` and a missing or null `ManagedScalingPolicy` key.
  - If the API instead returns an error for "no policy", sc_aws_read fails after 3 tries and the runner stops with "could not read the managed-scaling policy". That is fail-closed and nothing is written.
  - This is not verified live. The first A run, or a read-only `aws emr get-managed-scaling-policy --cluster-id j-... --profile scholarchain-ro` on the current cluster (which has no policy), would confirm it. I did not make that call.
- AWS CLI check, from local help only: `aws emr list-instance-groups` is an invalid choice in aws-cli 2.39.3. `aws emr describe-cluster` documents Cluster.InstanceGroups[] (InstanceGroupType, RequestedInstanceCount, RunningInstanceCount, Status.State) and Cluster.InstanceFleets / InstanceCollectionType. The new code uses exactly these.
- `emr list-instance-fleets` does exist in the CLI, but it is no longer used. Fleets are read from describe-cluster.
RISKS:
- The old sampler used list-instance-groups, so every earlier run's emr-capacity-samples.jsonl has instanceGroups null and a cost-inputs.json estimate of 0. This applies to the earlier experiment runs. Prior raw results are untouched. New runs now record real groups.
- cost-inputs.json now also carries `samplesWithoutInstanceGroups`. The node-hour sum counts only instance groups, so MASTER is included only if describe-cluster reports it, which it does. The comment "plus the primary" is accurate.
- exp-b-scale-4core may see CORE requested = running = 4 only once all four nodes are up. The check refuses before that. The human should start the run once the cluster is WAITING.
- The manifests changed text and the metrics lists, so the sha256 in the run record changes. The human re-pins approvedCommit after the commit, as planned.
- The root README.md (documentation-engineer) has no min = max wording, so nothing is owed there.
MANUAL ACTION REQUIRED: The human commits, re-pins approvedCommit (experiments/scripts/set-approved-commit.sh), and runs experiment A. SCHOLARCHAIN_EXP_SET_SCALING must not be set for A or B, because it is now refused in fixed mode.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer, then the human commit and re-pin. The live get-managed-scaling-policy response on a no-policy cluster is confirmed read-only (see ASSUMPTIONS).

Run record: no run was made. Manifests are edited but uncommitted, so none can be run yet. HEAD is ce13354 and the working tree is dirty with this change plus infra-engineer's parallel edits.

Raw result locations: none (no run).

Observed measurements: the offline test results above.

Failed runs: none.

Other uses in experiments/** and load-tests/**:
- Policy assumptions: only emr-pipeline.sh and the three manifests. load-tests/*.sh has none. exp-c-embedding-backlog.json, exp-d and exp-e mention a scaling policy for ECS, which is unrelated.
- list-instance-groups: the only code use was emr-pipeline.sh (old line 124), now removed. The only remaining mentions are in comments in lib.sh and emr-pipeline.sh saying the CLI lacks the operation, and in the test. scripts/** has none (grep across experiments, load-tests and scripts). list-instance-fleets was used only in the old emr_snapshot and is also gone.

---
Orchestrator notes (not part of the agent's report):
- The "no policy" response shape is observed live: deploy-engineer's preflight toggles-off-1 (check 3) ran
  `get-managed-scaling-policy` with scholarchain-ro on the no-policy cluster and got a successful response with
  ManagedScalingPolicy null (no error). The code's accepted shapes include that one; the test has a `{"ManagedScalingPolicy":null}` case.
- Earlier runs' cost-inputs (EMR node-hours 0) are a carried item for the Phase 15 report: Phase 14 AP7 cost estimates
  from the runner, if cited, must be taken from the bill, not cost-inputs.json.
