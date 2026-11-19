# Phase 12 wave 2, run A: infra-engineer report (verbatim)

Part A (the I-2 emulator fix, plus the I-4, I-6 and I-7 README statements) is complete. Part B
(the two plans) is blocked on the human: `SCHOLARCHAIN_STATE_BUCKET` is not set in the session
environment.

```text
STATUS: BLOCKED-ON
OWNER: infra-engineer
WORK ORDER: Phase 12 wave 2. Part A (emulator fix, I-2, I-4, I-6, I-7) is done. Part B (the two plans) is blocked on the human.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/scripts/emulator-check.sh
- /home/majorandres/scholarchain/infra/terraform/envs/emulator/main.tf
- /home/majorandres/scholarchain/infra/terraform/envs/emulator/variables.tf
- /home/majorandres/scholarchain/infra/terraform/README.md

COMMANDS RUN (all read-only; no apply, destroy, import, state, AWS write or sbt):
- terraform fmt -check -recursive (infra/terraform)
- terraform init -backend=false -input=false, then validate, in envs/emulator
- terraform validate in envs/course (it was already initialised)
- bash -n and shellcheck -x on the three scripts
- grep for localstack|4566|localhost
- grep of the IAM module for the deployment role
- command -v checkov
- bash scripts/plan.sh --analytics off --runtime off --out-dir /tmp/claude-1001/phase-12-plans (failed at preflight; see Part B)
- one env-presence check that the guard blocked (see RISKS)

TEST RESULTS: none (no sbt, by T1)

VALIDATION RESULTS: see "VALIDATION OUTPUT" below.

ASSUMPTIONS:
- Only the facts in I-2 are used. Everything else about AWS Emulator support is labelled "assumed" in the README.
- Kept `skip_requesting_account_id` off in the emulator root. `allowed_account_ids` and the module account ID need `sts:GetCallerIdentity`. That call is routed to the emulator endpoint, never a real account.
- The `emulator_endpoint` variable default is the fixed local address. The per-service `endpoints {}` block lists cloudwatch, cloudwatchlogs, dynamodb, ec2, ecr, iam, s3, secretsmanager, sfn, sqs and sts.
- The script also requires emulator credential file paths to contain `/emulator/`. This is a name check only; it never reads the files.

RISKS:
- The emulator files have not been exercised. By instruction I did not run `emulator-check.sh` or anything against the emulator. Provider endpoint keys and service coverage are validated only by `terraform validate`.
- Guard block: my env-presence check was blocked by guard class F1. It used an `echo "AWS_PROFILE=${AWS_PROFILE:-}"` expansion. I did not retry. It was not needed, because plan.sh itself checks the profile.
- Whether `TF_VAR_budget_email` is set is unknown. plan.sh checks the state bucket first and stopped there.

MANUAL ACTION REQUIRED: the human exports the variables below in the session environment (the values are the human's, from the bootstrap output and their own address). Then the orchestrator reruns the two plans.

BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE:
- `bash scripts/plan.sh --analytics off --runtime off --out-dir /tmp/claude-1001/phase-12-plans` exited 1 at step 1/6 preflight.
- The exact output was `RESULT: FAIL SCHOLARCHAIN_STATE_BUCKET is not set`.
- Blocking variable: `SCHOLARCHAIN_STATE_BUCKET`.
- `TF_VAR_budget_email` is also required, and its presence is unverified.
- No plan was produced, so no state was read and nothing was written. I did not discover, derive or set either variable.
- After both are exported, rerun exactly these two commands from /home/majorandres/scholarchain:
  1. `bash scripts/plan.sh --analytics off --runtime off --out-dir /tmp/claude-1001/phase-12-plans`
  2. `bash scripts/plan.sh --analytics on --runtime on --out-dir /tmp/claude-1001/phase-12-plans`

NEXT GATE: the human sets the two variables, then the plans run (wave 2 Part B). After that come the wave 3 code-reviewer review and the human plan sign-off.

(a) EMULATOR CHANGES
- `scripts/emulator-check.sh`
  - The default endpoint is `https://127.0.0.1:9297`, and `AWS_ENDPOINT_URL` is set to it when unset. Only the strict regex `^https://127\.0\.0\.1:9297/?$` is accepted; localhost and any other form are refused.
  - It requires `AWS_CA_BUNDLE`.
  - It accepts credentials from either `AWS_SHARED_CREDENTIALS_FILE` plus `AWS_CONFIG_FILE`, or `AWS_ACCESS_KEY_ID` plus `AWS_SECRET_ACCESS_KEY`. For the file form it only tests that the variables are non-empty and that the paths contain `/emulator/`. It never reads or prints a credential file.
  - Region must be `us-east-1`; it is set to that when unset, and anything else is refused. The script exports `AWS_EC2_METADATA_DISABLED=true` and `AWS_DISABLE_HOST_PREFIX_INJECTION=true`.
  - It still refuses the `scholarchain` and `scholarchain-ro` profiles, and still refuses unless `aws sts get-caller-identity` returns `000000000000`.
  - The usage header is rewritten for AWS Emulator, and `--help` now prints header lines 2 to 25.
  - The LocalStack regex and the 4566 example are gone.
- `envs/emulator/variables.tf`: new variable `emulator_endpoint`, default `https://127.0.0.1:9297`, with a validation that it is an https 127.0.0.1 address.
- `envs/emulator/main.tf`
  - The header now names AWS Emulator.
  - The provider keeps `s3_use_path_style = true` (this root only), `allowed_account_ids`, `skip_credentials_validation` and `skip_metadata_api_check`, and adds `skip_region_validation`.
  - A new `endpoints {}` block points all used services at `var.emulator_endpoint`.
  - Neptune, S3 Vectors, EMR, runtime_compute and budget_audit are still excluded.
- `README.md`
  - The emulator section is rewritten. It names AWS Emulator and separates Confirmed (the I-2 facts only) from Assumed (the per-module table).
  - It states the in-memory, one-Region, one-account and no-IAM-evaluation limits, and says the human starts it with telemetry off.
  - It gives the human's export commands, using the `~/.aws/emulator/9297/...` paths as literal text, followed by `scripts/emulator-check.sh`.
  - A new "Known limits and accepted gaps" section covers I-4 (the deployment role trusts the account, accepted for a single-user course account), I-6 (prices are estimates; real cost is measured from Cost Explorer and the budget after each run, before and after credits) and I-7 (EMR in-transit and local-disk encryption off, per T5).
  - The layout and open-items lines are updated.
- LocalStack: no reference remains in `infra/terraform/**` or `scripts/**`. The remaining grep hits are only the phrase "not localhost".
- I-4 matches the code. `modules/iam/main.tf` line 534 trusts `arn:aws:iam::<account-id>:root` unless `deployment_trusted_principal_arns` is set. I-3 and I-5 need no change.

(b) PLAN SUMMARY: toggles off
Plan not run (preflight failed). There is no checksum, no counts, no IAM, cost or stateful list, and no commit or tree state. The check that no hourly-billed resource appears is also not done.

PLAN SUMMARY: both toggles on
Plan not run, same reason.

(c) VALIDATION OUTPUT: saved in logs/phase-12-validation.log, wave 2 run A.

(d) checkov: not run (not installed). `command -v checkov` found nothing.
```

## Orchestrator notes

- The orchestrator's own presence check for the two variables was blocked by the guard (K2,
  `printenv`). It was not worked around. The presence check is left to plan.sh's preflight.
- Wave 3 (code-reviewer) is held until the plans have run. A plan failure may lead to changes
  in the Terraform files, and the review should see the final files.
