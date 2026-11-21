# Phase 07 — Human gate (2026-11-20)

**Decision: ACCEPTED after repair-01.** Phase 7 (the storage layer and the loader) passes the gate. The decisions are G1 to G18 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What is accepted
- **Code:**
  - `modules/storage/**`: the ports, the fakes, the contract suite, the S3, DynamoDB, Neptune and S3 Vectors adapters, `LoadMain` and `GraphReader`;
  - the Neptune-safe export and the semantic units in `modules/spark/**`;
  - the config keys in `modules/core`;
  - the AWS SDK entries in `build.sbt` and `project/Dependencies.scala`;
  - the renamed environment variables in hadoop, tests and datasets;
  - the loader IAM scope and the container environment names in `infra/terraform`.
- **The root `README.md`** (side wave D), approved by `review-report-readme-3.md`. Its three optional minor findings go into the next README edit.
- **Final gate:**
  - `sbt check` exit 0 in 760 s, with totals 192, 212, 217 (1 ignored: the AWS integration suite), 57, 325, 191 and 201, 0 failures, and the test marker updated (`logs/phase-07-validation-r1.log`);
  - every repair fix has a test shown failing before it (`logs/red-r1-*.log`).
- **Evidence (local fake stores only; no AWS call was made):**
  - The r4 export has 1,051 files, and all 23 export invariants are 0 (`w0-results/`).
  - The repair rerun (`logs/r2-*.log`) matches wave 3 exactly:
    - Neptune: 1,217,177 vertices and 4,725,500 edges, every label count equal to the manifest, and 200 of 200 sampled edges verified;
    - DynamoDB: 1,052 artifact items and 1,069,310 entity-link items, with 0 rejects;
    - S3: 1,024 evidence objects and the loader's own `loader-run-manifest.json`.
  - The second load skipped every stage, and the store files were byte-identical before and after.

## Dispositions
**Wave-4 review (`review-report.md`):**
- **Fixed in repair-01:** findings 1, 2, 3, 4, 5, 6, 7, 8 and 9, the parameter part of 11, and the wording of 14.
- **Closed by the complete repair-01 log:** finding 10.
- **Accepted as known:** finding 13 (G10).
- **Deferred to Phase 13:** finding 12 (G11).

**Repair-01 re-review (`review-report-2.md`, APPROVE):**
- **Carried to Phase 13, to be fixed before the first real load:** minor findings 1 and 2 (G15).
- **Recorded:** nits 3 to 7 (G16).

## Open before Phase 14 (human)
- Rerun both Terraform plans and compare them (G14).
- Supply the missing container settings in Phase 13 (G13).
- Settle the AWS check list (G7, G17) with the human-run integration suite and the small run.
- After this commit, delete `modules/storage/target/w3-fake`. Keep `modules/spark/target/w3-r4` (G9).

**Accepted commit (as recorded in commit.txt):** 38937aab539a3fbdc865e1f504e167ac3cb4d6e5
