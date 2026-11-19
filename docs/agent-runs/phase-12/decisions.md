# Phase 12 — human decisions

## At the bootstrap stop (after wave 1, 2026-11-19)
- **I-1. Wave 1 is accepted.** The planning session read the bootstrap stack: one bucket, versioned, SSE-S3, public access blocked, owner-enforced, TLS-only, `prevent_destroy`, with no account ID in any file. The human applies it.
- **I-2. The emulator is AWS Emulator, not LocalStack** (github.com/aws/aws-emulator, the instructor's bonus). infra-engineer fixes `scripts/emulator-check.sh`, `envs/emulator` and the README section in wave 2, before the plans. The facts, from its docs (checked 2026-11-18):
  - The endpoint is `https://127.0.0.1:9297`. Use 127.0.0.1, not localhost: S3 needs path-style requests.
  - Credentials come from a file, not from key variables:
    - `AWS_SHARED_CREDENTIALS_FILE=~/.aws/emulator/9297/emulator_credentials`;
    - `AWS_CONFIG_FILE=~/.aws/emulator/9297/config`.

    The script accepts this as well as key variables, and it still refuses a real-account profile.
  - The TLS certificate is self-signed. Set `AWS_CA_BUNDLE=~/.aws/emulator/9297/ca.pem` for the CLI and the provider.
  - Set `AWS_EC2_METADATA_DISABLED=true` and `AWS_DISABLE_HOST_PREFIX_INJECTION=true`. Region `us-east-1`. `aws sts get-caller-identity` returns `000000000000`, so the account check stays as it is.
  - The provider needs path-style S3 (`s3_use_path_style`) in the emulator root only, and must not request credentials from a real account.
  - The emulator keeps state in memory only, has one Region and one account, and does no IAM policy evaluation. Terraform support varies by service. Neptune, S3 Vectors and EMR support is unconfirmed, so they stay out of the emulator root.
  - The human starts it with telemetry off.
  - The README section names AWS Emulator, says which support is confirmed and which is assumed, and gives the human's commands.
- **I-3. Expiration tag 2026-12-31 is kept.** The course stack is torn down after the runs anyway.
- **I-4. The deployment role trusting the account is accepted as a known limit** for a single-user course account. It is listed in the README, and code-reviewer checks it in wave 3.
- **I-5. Seven buckets, one per purpose, are kept.** Lifecycle and access rules differ by purpose. Phase 7 gives core configuration one bucket name per purpose instead of one bucket with prefixes.
- **I-6. Prices are estimates from memory.** They are accepted for the gate. The real cost is measured from Cost Explorer and the budget after each run, before and after credits.
- **I-7. EMR encryption in transit and at rest on local disks stays off** (T5: no customer key). Stated as a gap in the README and the report.

## At the Phase 12 gate (review REQUEST_CHANGES, 2026-11-19)
Both plans are clean: toggles off gives 158 to add, sha256 `a57b8d82…`; both on gives 191 to add, sha256 `ff144728…`. Both have 0 to change and 0 to destroy. Neither is signed, because the repair changes the configuration.
- **I-8. Fixed in repair-01:**
  - **1 (MAJOR), cleanup keeps the evidence.** By default `cleanup.sh` removes every hourly and costly resource and the regenerable buckets (raw, curated, graph, rag, artifacts). It keeps the `reports` and `logs` buckets and their contents, and the state bucket. Deleting the kept buckets needs a separate explicit flag. That flag refuses unless an archive location is named and a listing with checksums of what was archived exists. The listing of what will be deleted, and of what is kept, comes first.
  - **2 (MAJOR), EMR delete permission.** Add `s3:DeleteObject` to the EMR instance role, scoped to the curated, graph and reports prefixes it writes.
  - **3:** cleanup runs no unlisted apply. Any change it makes before the destroy is shown first, and it refuses a plan that adds or replaces anything.
  - **4:** remove the EMR-managed-policy tag from the `api` security group.
  - **5:** scope the loader role to the tables it loads; no write to `EvidenceBundle` or `QuerySession`.
  - **6:** the root passes the api and Neptune ports to the network module from one value.
  - **7:** scaling targets, cooldowns and alarm thresholds become variables with the current values as defaults (CLAUDE.md: no hard-coded thresholds).
  - **8:** README: 4 alarms; the EMR cap is 1 primary plus 4 scaled nodes, with the cost corrected.
  - **9:** regenerate the bootstrap lock file to match `~> 6.73` with 6.73.0 selected. Its applied state is unaffected.
  - **10:** `emulator-check.sh --apply` refuses inside an agent session, as `cleanup.sh` does.
  - **11:** `plan.sh` sets `umask 077`.
  - **13:** correct the worker-scaling comment.
  - **15:** a TLS-only deny on the DLQs.
- **I-9. Deferred:**
  - 12 (`GetSecretValue` on the api task role) goes to Phase 10, which decides how the app reads its secrets.
  - 14 is already corrected in the validation log.
  - 16: the 30-day log expiry is enough for the course runs. The human checks with `aws cloudtrail describe-trails` that no other trail exists, so this one stays free.
- **I-10. Versioning stays on the 4 buckets that have it.** Curated and graph data are regenerable from the pipeline. The logs bucket is protected by I-8 item 1, not by versioning.
- **I-11. Deletion protection stays off for DynamoDB and Neptune in `course`.** The environment is torn down after each run (T11), and cleanup keeps the evidence (I-8 item 1).
- **I-12. After the repair:** `fmt`, `validate`, `bash -n` and `shellcheck` run again. The human reruns both plans; each must still show 0 to change and 0 to destroy. Then code-reviewer re-reviews the repair against `review-report.md`, and the human signs the two new checksums.
- **I-13. `terraform fmt` on infra-engineer's own files counts as a tool, not a shell write**, as P5-18 rules for scalafmt. Stop-hook refusals naming `modules/spark/**` during this phase are Phase 6's work in progress and are expected under T1.

## At the Phase 12 gate after repair-01 (re-review APPROVE, 2026-11-19)
- **I-14. Repair-01 is accepted.** Plans: toggles off 160/0/0, sha256 `da17557b…`; both on 193/0/0, sha256 `b2ad5cbd…`. The human signs these as the reviewed configuration. Nothing is applied now. The first apply (Phase 14) uses a fresh plan, compared against this one, because Phase 13 may still change infra.
- **I-15. Re-review findings:**
  - **1 (evidence lifecycle) is accepted.** The logs bucket expires objects after 30 days, and the reports bucket expires noncurrent versions after 30 days. Before any cleanup, the evidence the report needs is copied into `docs/agent-runs/**` with the account ID redacted. The script text "KEEP … every object" is corrected in Phase 13.
  - **2 (plan file modes) is accepted.** `/tmp/claude-1001` is mode 0700 and owned by the human. The human deletes the signed `.tfplan` files after signing. Phase 13 makes `plan.sh` chmod existing output.
  - **Notes 3, 4 and 6 go to Phase 13**, when infra-engineer writes the deploy scripts: the list-mode message; a `validation` block that keeps EvidenceBundle and QuerySession out of `loader_writable_tables`; the README cost arithmetic.
  - **Note 5:** the DynamoDB `RunLedger` and `EvidenceBundle` rows that grading needs are exported to the reports bucket and to `docs/agent-runs/**` before cleanup. That step goes into `run-bounded-pipeline.sh` or the Phase 15 procedure.
  - **Note 7:** the account ID is redacted from any plan or cleanup output kept as evidence.
