# Phase 07 — repair 01

The wave-4 review (`review-report.md`) returned REQUEST_CHANGES. The human's rulings are G1 to G11 in `decisions.md`. Every rule of `prompt.md` still applies:
- no AWS call;
- no Git command beyond `git status` and `git diff`;
- no commit;
- one sbt process at a time.

## Wave R1: storage-engineer and infra-engineer, in parallel (their files do not overlap)

### storage-engineer (`modules/storage/**` and the storage keys of the core config only)
Each fix comes with a test that fails before the fix and passes after it.

1. **Finding 1: the loader's own run manifest.**
   - The loader writes its manifest under its own file name, `loader-run-manifest.json`, never Spark's `run-manifest.json`.
   - In `LoadService`, `Right(Conflict)` from `writeManifest` makes the stage FAILED. Only Written or Skipped count as success.
   - **Test:** a fake store already holding a different `run-manifest.json` at the same root still gets the loader manifest. A conflicting `loader-run-manifest.json` makes the stage FAILED.
2. **Finding 2: skip only when the latest attempt succeeded.**
   - `resolve` looks only at the highest attempt number. It skips only if that attempt is SUCCEEDED. If the latest attempt is FAILED or RUNNING, the stage is Refused with the `--reload` message, and the exit code is not 0.
   - **Ledger reads:** `existing` reads every ledger record of the run, page by page. If the port cannot page, refuse when the limit is reached; never reuse a stage name.
   - **Test:** attempt 1 SUCCEEDED, attempt 2 FAILED, then a plain load gives REFUSED and a non-zero exit.
3. **Finding 3, code side** (G1):
   - Replace the hard-coded `"graph"` and `"reports"` purpose prefixes with `storage.prefixes.graph` and a new `storage.prefixes.reports`. Keep today's values as the defaults, and handle the trailing `/` in one place.
   - Report the exact keys the loader writes on AWS, so that infra-engineer's IAM scope can be checked against them.
4. **Finding 5: invariant failures.** `LoadManifest` refuses, in both `plan` and `load`, a manifest whose `allInvariantsHold` is false, or that lacks the field, or whose `invariantFailures` has any non-zero value. The refusal names the failing keys. Test both cases.
5. **Finding 6: no stray files.** Before each `StartLoaderJob`, list the prefix. The objects there must equal the manifest's files for that prefix, by name and size. Otherwise refuse the stage and name the extra or missing files. The fake does the same over its directory. **Test:** a stray CSV gives REFUSED.
6. **Finding 7: ledger results.**
   - **Order:** the ledger stage is created before `StartLoaderJob`.
   - **Start:** `runStage` acts on `StartResult`. It proceeds only when the stage was started by this process. Each `LoadMain` run gets one load ID, recorded in the stage attributes. `AlreadyExists` with this load ID and status RUNNING (a lost response that was retried) counts as started. Any other `AlreadyExists` is Refused.
   - **Finish:** a `FinishResult` other than success makes the stage FAILED. It is never reported LOADED.
   - **Tests:** the lost-response retry, and two loaders on one run.
7. **Finding 8: rejects.**
   - **Cap:** the reject-list cap comes from config. When the cap is reached, the file ends with one line `{"truncated":true,"omitted":N}`, and the stage counts hold both `rejectsListed` and `rejectsOmitted`.
   - **File key:** the reject file key includes the stage name, attempt included, so a reload writes its own file. A Conflict on the reject file makes the stage FAILED.
   - **Any reject:** more than 0 rejects makes the stage FAILED, names the file, and calls `EntityLinkCacheGuard.fail`. That removes the dead branch.
8. **Finding 9: path search by increasing depth.** `GraphReader` runs the per-hop-count path templates for 1, 2, … up to k in order, and stops at the first one that returns a path. The window filter applies to every relationship in each template. There is no `*1..k` template with `ORDER BY length(p)`. Every template stays constant, with values in parameters only. **Test:** the reader stops at the first hop count that has a result.
9. **Finding 11: parameters into config.** Move these into config, with today's values as defaults and validation in the loader:
   - the verification sample (200);
   - the ledger page size;
   - the entity-link chunk size (1,000);
   - the reject cap (100,000);
   - the GetVectors batch size (100).

   List the key names in the report.
10. **Finding 14: wording only.** Add one comment at the `mention_key` definition: the key also holds work entities (888,493 mentions plus 180,817 works on r4). Do not rename the attribute, because Terraform defines it.

**Gate:** `sbt check` green.

### infra-engineer (`infra/terraform/**` only)
1. **Finding 3 (G1).** In `modules/iam/main.tf`, in the loader policy only:
   - add `s3:PutObject` on `<graph bucket>/<graph prefix>*`;
   - add `s3:GetObject` and `s3:PutObject` on `<reports bucket>/<reports prefix>*`.

   Take the prefixes from one variable with today's defaults (`graph/`, `reports/`). Add no `s3:DeleteObject`, and change no other role.
2. **Finding 4 (G3).**
   - Update the container environment block in `envs/course/main.tf` (lines 221 and 228-229) and `infra/terraform/README.md:415` to the Phase 7 names. Every `SCHOLARCHAIN_*` variable that `ConfigLoader` requires with no default must be set from a Terraform value. Cite the config file that lists them.
   - Remove the names that no longer exist (`SCHOLARCHAIN_DATA_BUCKET`, `SCHOLARCHAIN_DYNAMODB_TABLE_*`).
   - No secret values. API keys stay as they are wired today.
3. **Verification:** `terraform fmt -check -recursive`, then `terraform init -backend=false` and `terraform validate` in `envs/course`. Run no plan and no apply. The report names the human step: rerun both plans before Phase 14, and expect them to differ from the signed Phase 12 checksums (I-14).

## Wave R2: storage-engineer reruns wave 3 on fake stores
- **Commands:** `LoadMain plan`, then `load --fake` twice, on the r4 export in `modules/spark/target/w3-r4`, into a **new** fake directory `modules/storage/target/w3-fake-r1`. Do not delete the old directory.
- **Expected:** the same counts as wave 3, and every invariant check passes. The second load writes 0 new items and skips every stage.
- **New checks:**
  - the loader manifest file exists;
  - the reject file is absent, because there are 0 rejects.
- **Report:** counts, times, and a byte-identical check of the store files between the two loads.

## Wave R3: gate and re-review
1. **The orchestrator runs `sbt check` alone (finding 10).** The saved log must end with:
   - the final `[success]` line;
   - "Test marker updated";
   - `git status --short`.

   Do not hand the log to the reviewer until the run has ended.
2. **code-reviewer** re-reviews the repair against `review-report.md` and G1 to G11, read-only, and saves `review-report-2.md`.

Save each agent report as `agent-report-<agent>-r1.md`. Stop at the human gate. Commit nothing. Do not touch `README.md`; documentation-engineer updates it after this gate.
