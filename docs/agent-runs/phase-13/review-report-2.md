STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 13 repair round re-review (read-only), checked against `docs/agent-runs/phase-13/review-report.md`, findings 1 to 21. Archive as `docs/agent-runs/phase-13/review-report-2.md`.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: All reported, not observed by me.
- `logs/r1-check.log`: CHECK-GATE 1 to 5 PASS, "checked 29 shell files", `RESULT: PASS every gate passed`, rc=0. The run was on a dirty tree.
- `logs/r1-mask-test.log`: masking test PASS with a fake account. Its four inputs (ARN, bucket name, ECR host, two numbers one character apart) are all masked.
- Storage r1: red 5 of 18, green 18 of 18, `sbt check` exit 0 with 375 storage tests passed (`logs/storage-r1-check.log`).
- Human r1 plans: p13-off-r1 160/0/0, sha256 56832e86…; p13-on-r1 194/0/0, sha256 8d00718f…. Both are review-only (dirty tree).
VALIDATION RESULTS:
- I read every repaired script in full: `plan.sh`, `deploy.sh`, `cleanup.sh`, `check.sh`, `run-bounded-pipeline.sh` from line 140, `run-experiment.sh` lines 100-189, `lib/common.sh`, `emr/fetch-and-run.sh`, and the headers of `emr/hadoop-job.sh` and `emr/er-resolve.sh`.
- Storage: `NeptuneLoading.scala:120-311`, `LoadService.scala:545-631` and `:1000-1059`, `NeptuneAdapters.scala:150-182`, and `Phase13LoaderSpec.scala:140-307`.
- Docs: `docs/agents.md` lines 36-43, 445-459 and 570-636; `README.md` lines 378-487; `infra/terraform/README.md` lines 118-123, 300-460, 530-620 and 740-810.
- Terraform: the `envs/course` variable and module wiring, and `terraform.tfvars`.
- Plans: `p13-on-r1.record` and `p13-on-r1.txt` (grep only). The EMR instance type shows m5.large at lines 1911 and 1930. No resource-address (`#`) line holds a 12-digit number (count 0).
- I re-read the cited lines of every finding below.
ASSUMPTIONS:
- ECR error messages name the registry ID, and a failed `aws s3 cp` prints the destination URI. This is from my knowledge of the CLI; I did not run either.
- Neptune `GetLoaderJobStatus` fails for a load ID the cluster does not know, for example after the cluster is recreated. Also from knowledge, not verified.
RISKS:
- Nothing new has run against AWS. The masking, the `runIdsFound` selection, the Terraform timeouts and the G15 refusal are verified only by reading and by local tests.
- An untracked path anywhere makes `plan.sh --require-clean`, `deploy.sh` and the pipeline refuse. This includes the `docs/agent-runs/phase-14` to `phase-17` folders and any `archive-evidence.sh` output written mid-window. This is correct, but it is friction during Phase 14.
MANUAL ACTION REQUIRED:
- The human ratifies the factory diff at the gate (J4; `docs/agents.md` limit 15 plus the tier-3 changes), then restarts the session.
- After the commit, every plan meant for deploy must be made again with `--require-clean`. `deploy.sh` now refuses the archived r1 records, by design.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human phase gate (ratify the factory diff, commit). Phase 14 AP7 then follows the sequence in `infra/terraform/README.md`.

VERDICT: APPROVE

No CRITICAL or MAJOR finding remains. Findings 1 to 7 are closed. Finding 16 is partly closed (MINOR). The new findings are MINOR or NIT, and none blocks the gate.

PER-FINDING TABLE (fixed in this round)

| # | Status | Evidence |
|---|---|---|
| 1 | CLOSED | `deploy.sh:168` refuses a dirty tree now. `:177-180` refuses a record whose `tree_infra_scripts` or `tree_all` is not `clean`, or is missing. This check sits before the `--no-push` branch (`:199`, `:204`), so it applies in every mode. `plan.sh:127-129` makes `--require-clean` refuse if either tree is dirty. `infra/terraform/README.md:350-355`, `:540` and `:790-796` say this. The r1 records say `dirty`, so `deploy.sh` would refuse them (as intended). |
| 2 | CLOSED | `NeptuneLoading.scala:137-165`: a latest attempt that is RUNNING or FAILED and has a load ID asks Neptune. It refuses on Queued or InProgress, and when the status call throws. It proceeds on Succeeded or Failed. A RUNNING attempt with no load ID refuses unless `--confirm-no-neptune-job`. Called through `LoadService.scala:617-631`, at `:644` and `:1006`. Failing input 3 is handled: an annotate failure leaves the stage RUNNING and prints the load ID (`:229-234`), and a later reload refuses. Tests are at `Phase13LoaderSpec.scala:208-307`. The confirmation never overrides a recorded load ID (the `case Some(loadId)` branch comes first; test at `:287`). See N1 for the residual. |
| 3 | CLOSED | `envs/course/variables.tf:231-240` adds the root variable (default `m5.large`, allowlist of two types). `main.tf:196` passes it to the module. `plan.sh:81-85` and `:101-102` add the option, `:159` passes it as `-var`, and `:195` and `:205` print and record it. The r1 record holds `emr_primary_instance_type=m5.large`. The cost table row is `infra/terraform/README.md:121`. |
| 4 | CLOSED (the three named sites) | `common.sh:125-127` runs the account pass twice. `plan.sh:146-147` and `:155-160` mask the terminal copy; the raw text is only in `NAME.txt` (0600). `deploy.sh:221-224` and `:304-305`: the raw apply output goes to `apply-NAME.log` (0600). `cleanup.sh:231-232`, `:271` and `:312-357` mask theirs. Runtime mask test PASS. The human reports no 12-digit number in the r1 terminal output. The AWS CLI error paths remain (N2). |
| 5 | CLOSED (J8) | `infra/terraform/README.md:542-544`: step 6 uses `--smoke-health-only` (`:576-580`), and step 8 runs the full `smoke-test.sh --aws` as the Phase 14 gate (`:603-604`). `README.md:404` matches. |
| 6 | CLOSED | `README.md:484` adds the RESEARCHER_NOT_FOUND limit past 10,000 name matches, citing J6. |
| 7 | CLOSED (proposed; ratification pending) | `docs/agents.md`: limit 15 at `:610-621`, the introduction at `:453-454`, limit 9 at `:579`, the backstop paragraph at `:623-630`, and the source at `:41-43`. I checked the claim "settings.json sets neither `defaultMode` nor `disableBypassPermissionsMode`": grep finds 0 matches. No hook or settings file changed in this round (factory report hashes). |
| 8 | CLOSED | Every Terraform call that reaches AWS now runs under `timeout "${SC_TF_TIMEOUT}"`: plan.sh, deploy.sh, run-bounded-pipeline.sh, archive-evidence.sh and cleanup.sh (grep). Left without a timeout: `validate` (local), `check.sh` (`-backend=false`) and `emulator-check.sh` (emulator only). |
| 9 | CLOSED | `fetch-and-run.sh:20-23`, `hadoop-job.sh:36-39` and `er-resolve.sh:53` refuse when `CLAUDECODE` is set. The headers document that an empty profile is legitimate on the node. This does not break the EMR node: `CLAUDECODE` is not set there and no profile is checked. NIT N5. |
| 10 | CLOSED | `check.sh:112-115` adds the `experiments` and `load-tests` `*.sh` files. The r1 log shows "checked 29 shell files". |
| 11 | CLOSED (logic only; unverified until a real run) | `run-bounded-pipeline.sh:463-483`: a graph run counts only when its `run-manifest.json` (or `export/load-manifest.json`) has LastModified at or after the execution start minus 120 s. A WARNING prints when the count is not 1. The prefix layout matches core's `graph = "graph/"`. AP7 steps 5 and 7 say to stop if there are none or several. |
| 15 | CLOSED | `README.md:406` and `infra/terraform/README.md:369-376` now say `container_definitions` shows `(known after apply)`, and that integrity holds through the saved plan's sha256. |
| 16 | PARTLY | Fixed: `infra/terraform/README.md:754-758`, and `README.md:483` and `:404`. Still stale: `README.md:401` still ends "The human confirms that reading at the gate (… "Wave 2 log")", although J3 decided it. MINOR, documentation-engineer. |
| 18 | CLOSED | `deploy.sh:296-298` re-hashes the plan right before the apply and fails with "nothing was applied". NIT N7. |
| 19 | CLOSED | `run-bounded-pipeline.sh:229-232` and `run-experiment.sh:163-166` have no fixed fallback; they read tfvars, then `AWS_REGION`, then `AWS_DEFAULT_REGION`, else refuse. `--upload-only` does not refuse in the normal setup, because `envs/course/terraform.tfvars:2` sets `region`. The only `us-east-1` left is the emulator constant. |

RECORDED FINDINGS (not fixed): none made worse by this round
- 12: The stage-args logic at `run-bounded-pipeline.sh:156-187` is unchanged.
- 13: `deploy.sh:271-275` is unchanged; an existing tag is still not digest-checked.
- 14: `run-experiment.sh:129-130` is unchanged; only the Region refusal was added.
- 17: No IAM change. The orchestrator's comparison shows the r1 plan bodies are identical apart from file names.
- 20: No services change in this round.
- 21: infra-engineer used no `sed -i`. storage-engineer tried one on `LoadService.scala`; the guard blocked it before anything changed, and it was redone with Edit and disclosed. Process note only.

REGRESSION CHECKS
- **plan.sh:**
  - `--emr-primary-type` rejects bad values (exit 3) and is passed on every plan. Recording it when analytics is off is harmless; the summary says it applies only when analytics is on.
  - `PIPESTATUS[0]` after `||` is the `timeout`/terraform exit code: 2 (changes) is captured, and 124 is reported.
  - The PLAN-SUMMARY lines grep the raw `NAME.txt` unmasked. Today no resource-address line holds a 12-digit number (count 0 in p13-on-r1.txt).
- **deploy.sh:** the tree refusal, the re-hash and the `--no-push` path are correct. `apply_rc` comes from `PIPESTATUS[0]`, so a `tee` failure cannot hide a failed apply.
- **cleanup.sh:** It now sources `common.sh` (no name clash). A plan or apply that fails in its pipelines still stops the script (`pipefail` plus `set -e`). It prints no RESULT line, as before, so this is not a regression.
- **Terraform timeouts:** The default of 7200 s per call is generous enough for Neptune and EMR. A TERM in the middle of an apply could leave a backend lock. That is an accepted operational risk, not a defect.
- **CLAUDECODE in `scripts/emr`:** fine on the node. `--help` now refuses inside an agent session (N5).
- **storage `--confirm-no-neptune-job`:** it cannot override a recorded load ID. One fail-closed path has no human escape (N1).
- **`docs/agents.md` limit 15 and README sections 8 and 9:** limit 15 is accurate. README section 8 has drifted from the scripts (N3).

AP7 SEQUENCE CONSISTENCY (`infra/terraform/README.md:533-611`)
- **J1:** step 2 is `plan.sh --analytics on --runtime off --require-clean --emr-primary-type m5.xlarge`, then `deploy.sh --no-push`. This is allowed, because `runtime_enabled=false`.
- **J8:** step 6 is `plan.sh --analytics off --runtime on --require-clean`, then `deploy.sh --smoke-health-only`. Step 8 is `smoke-test.sh --aws URL`, the full smoke gate.
- **Flags and paths match the scripts:**
  - plan.sh: `--analytics`, `--runtime`, `--name`, `--require-clean`, `--emr-primary-type`; default out-dir `/tmp/scholarchain-plans`.
  - deploy.sh: `--plan-record`, `--approved-sha256`, `--no-push`, `--smoke-health-only`.
  - run-bounded-pipeline.sh: `--upload-only`, `--profile`, `--slice`, `--run-label`.
  - smoke-test.sh: `--aws URL`.
  - The package and pipeline records default to `/tmp/scholarchain-records`, which is where deploy.sh and the pipeline look.
  - Step 7's `graph/run=` matches core's prefix.
- **Order:** the step 6 plan with analytics off destroys the EMR cluster after the pipeline finished, which is intended and stated at `:577`.

NEW FINDINGS (ranked)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MINOR | `modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala:140-155` | (1) A load hits the bounded wait, so the stage is FAILED with a load ID. (2) The run window ends with the toggles-off plan, which destroys Neptune. The DynamoDB ledger stays. (3) The next window recreates Neptune and runs `load --reload` for the same run. `GetLoaderJobStatus` for the old ID fails every time, so the stage is always refused. `--confirm-no-neptune-job` does not apply, by design. | The run's Neptune stages are blocked forever with no flag-based human escape. The only ways out are ledger data repair (a human, destructive action) or a new pipeline run. The message "Wait for the job, or check it in Neptune, then run again" is misleading here. Not a Phase 14 blocker: within one cluster's lifetime, the status is known. | storage-engineer | Read `reloadBlock` (the `Left(msg)` branch blocks unconditionally) and `NeptuneAdapters.status` (the throw is retried only when transient). The storage report, RISKS paragraph 2, admits it. |
| N2 | MINOR | `scripts/run-bounded-pipeline.sh:272`, `scripts/deploy.sh:283` | An upload of a jar or wrapper fails (network, KMS or access). `aws s3 cp` prints its failure line with `s3://<artifacts bucket>/…` on stderr, unmasked, and the bucket name holds the account number. An ECR `describe-images` failure after a push names "the registry with id <account-id>". | The AWS CLI error paths bypass `sc_mask_registry`, so U2 is only partly closed. `README.md:383` ("never prints … the account number") overstates this. `archive-evidence.sh` still refuses a 12-digit number, so committed evidence is protected; only the terminal is exposed. | infra-engineer (README text: documentation-engineer) | Read both lines: stderr is not redirected or masked. The masking covers only Terraform output (`infra/terraform/README.md:322-325` says exactly that). |
| N3 | MINOR | `README.md:381`, `:401`, `:416`, `:447` | A reader follows README section 8: plans with row 3's usage, then deploys. Row 3 and the "checked against --help" table (`:447`, "Match: yes") show plan.sh's usage without `--emr-primary-type`, and row 3 never says a deployable plan needs `--require-clean`. Item 4 (`:401`) leaves out the new refusal of a plan record made on a dirty tree. `:381` says "No plan has been produced by these scripts", but four plans were (p13-off, p13-on and both r1 runs). | The documentation does not match the scripts. It is fail-safe, because `deploy.sh` refuses with a message naming `--require-clean`. Finding 16's leftover at `:401` is in the same paragraph. | documentation-engineer | Compared `README.md` lines 381, 398-404, 416 and 447 with `plan.sh:5-11` and `deploy.sh:14-19`. |
| N4 | NIT | `scripts/plan.sh:117-129` | The tree state is recorded at step 2, before init and plan. An edit to Terraform made while the plan runs (minutes) gives a record that says `clean` and a plan built from uncommitted code. | A narrow gap left in finding 1's provenance. Fix: check the tree state again after the plan, and refuse or record `dirty` if it changed. | infra-engineer | Read the order of steps 2, 3 and 5. |
| N5 | NIT | `scripts/emr/hadoop-job.sh:36-39` (also `er-resolve.sh:53`, `fetch-and-run.sh:20`) | An agent runs `bash scripts/emr/hadoop-job.sh --help`: exit 2, because the CLAUDECODE check comes before argument parsing. | Contradicts `README.md:389` ("`--help` of every script" for agents). Cosmetic. | infra-engineer | Read the line order. |
| N6 | NIT | `infra/terraform/envs/course/variables.tf:232`; `scripts/check.sh:12` | The variable description says m5.xlarge costs "about 0.096 USD per hour more"; README `:121` and `:541` say +$0.12, which includes the EMR fee. The check.sh header still lists gate 2 without `experiments/` and `load-tests/`. | Text drift. | infra-engineer | Read both. |
| N7 | NIT | `scripts/deploy.sh:293-298` | The plan file changes between approval and apply. The script exits 4 ("FAILED after a write began") and writes a FAIL record with `lastStep=apply`, although nothing was applied, and with `--no-push` nothing was written at all. | The exit code is misleading. Exit 2 (refused) fits better. | infra-engineer | Read `writes_started="yes"` at `:294`, before the re-hash. |
| N8 | NIT | `infra/terraform/README.md:562`, `:583-588`, `:604` | AP7 steps 3, 7 and 8 run `terraform output` with no `AWS_PROFILE=` prefix, unlike every other line. | In a shell with no profile exported, the S3 backend read uses the default credential chain or fails. This is usability only. | infra-engineer | Read the block. |

FINDINGS BY OWNER
- infra-engineer: N2, N4, N5, N6, N7, N8 (all recordable for Phase 14)
- storage-engineer: N1 (recordable; must be fixed before any reload on a recreated Neptune cluster)
- documentation-engineer: 16 (partly), N3, and the README text part of N2 (cheap; better fixed before the commit, but not blocking)
- human: ratify the factory diff (finding 7, J4) at the gate

BLOCKS THE GATE: nothing.
RECORD FOR PHASE 14:
- N1 to N8.
- 16 (README:401).
- 12, 13, 14, 17, 20 and 21, unchanged.

SPEC-GATE CHECKLIST
- **Non-cloud validation (`scripts/check.sh`): PASS, reported.** r1-check shows gates 1 to 5 PASS and rc=0, run after the storage change. Gate 2 now covers 29 shell files. It ran on a dirty tree.
- **Terraform planning reproducible, checksum archived: PASS, with a caveat.** The r1 plans are 160/0/0 and 194/0/0, their checksums are in `logs/human-plans.txt`, and the records carry the commit, both tree states and the EMR type. Both are review-only, because they were made on a dirty tree. A deployable plan must be made at the committed HEAD with `--require-clean`, and `deploy.sh` enforces this.
- **Deployment needs the documented approval: PASS.** Finding 1 is closed. The refusal set now includes a dirty record in every mode and a re-hash before the apply. Only the saved plan file is applied.
- **Smoke test runs a real bounded collaboration query: PASS by design.** The local run passed earlier; the AWS mode has not run. J8 puts the full smoke after the load (AP7 step 8).
- **README reproduction uses the same scripts: PASS, with MINOR drift** (N3, and finding 16 at `:401`). The AP7 sequence, which is the single copy, matches the scripts.
