# Phase 14 — Human gate (2026-11-25)

**Decision: ACCEPTED, with the cost overrun recorded.** Phase 14 (apply and deploy through human approval) passes
the gate. The decisions are K1 to K34 in `decisions.md`, the approvals are in `human-approvals.md`, and the
orchestrator's account is `final-report.md`. The accepted commit is stated at the end of this file and in
`commit.txt`.

## What the human checked
- **Every applied plan:** before each approval, a second reviewer read the plan read-only (`terraform show` of the
  saved `.tfplan`, account number masked): sha256, commit, clean tree, counts, and every create, change, replace and
  destroy line. Plan 12 (K30) showed an unexplained Cloud Map replacement, was refused and never applied.
- **The code changes:** the K31, K32, K33 and K34 diffs were read in full before each commit, with the files they
  depend on (the retry helper, the error mapping, the Terraform resource names, the signer's test values).
- **The spec gate, item by item** (`final-report.md` section 1):
  - services healthy and ready: `/healthz` 200 and `/readyz` 200 in the 22:51Z full smoke;
  - image digests match the commit: tag `bc78a8f4c024` in all three repositories, used by api:4 and
    worker-service:4; HEAD then moved to `066ef74` (K34), a scripts-only change;
  - evidence-backed smoke query on loaded data: full smoke 6 of 6, the query `answerStatus=VERIFIED`, the evidence
    lookup 200;
  - no critical alarm active: only the account billing alarm and two ECS scale-in alarms on idle services;
  - deployment report archived: `reports/deployments/2026-11-23-course.md` and its copy in this folder.
- **The load and the vectors** (from the loader and worker output in the human's shell): Neptune on db.r6g.large,
  vertices and edges LOADED in 58 min, verification 12 of 12 counts equal and 0 failures of 200 sampled edges; 500
  of 500 units embedded, 0 rejected.
- **Nothing left running:** after toggles-off plan 17 (0 to add, 0 to change, 31 to destroy), a read-only count
  showed 0 Neptune clusters, 0 NAT gateways, 0 ECS clusters, 0 active EMR clusters and 0 Elastic IPs.
- **What is committed:** `evidence/phase-14-close/` was made by `archive-evidence.sh` (exit 0). Every file in this
  folder and in `reports/deployments/` was scanned before the commit: no email address, no account number, no key.
  The 38 matches of the key scan are the Terraform type `aws_secretsmanager_secret`; the one 12-digit match is
  inside a sha256. The names of two API Gateway APIs of other projects were removed from three files.

## What is accepted
- **Code (already committed, 14 commits, each reviewed before the human committed it):** 459e821 (K6), 1e39520
  (K9), 5bce77e (K11), eb0d885 (K14, K15), aedb1ea (K17), a57926a (K18), 3c83387 (K21), 2f899a8 (K22, K24), 89712b4
  (K26, K27), cd85ede (K29), 11ecc73 (K30), 0c8921f (K31, K32), bc78a8f (K33), 066ef74 (K34).
- **The AP7 run (instructor condition A1):** run 8, at commit 89712b4, SUCCEEDED in 39 m 21 s with the exports stage;
  run ID `sc-run:v1:9177977c…6f92`; 1043 export files; all 23 export invariants hold.
- **The runtime:** deployed, loaded and answering with evidence on AWS, then turned off the same day (K3).

## Cost
- The bound was $3 (AP11), raised by the human to $5 (K19) and $9 (K25).
- The estimate at the close is about **$9.5 to $10.5, about $0.5 to $1.5 over the bound**. Runtime window 2 ran about
  5.8 h instead of 3 h, because K33 and K34 were found live while Neptune db.r6g.large billed, and the bulk load's
  Neptune I/O was never estimated.
- **Accepted.** The billed total from Cost Explorer replaces the estimate in `cost-log.md`. Voyage (117,882 tokens)
  and the two smoke-test model calls are priced from the providers' dashboards.
- **For Phase 15:** less of the $25 remains than the draft assumed. Neptune windows are costed from the measured
  58-minute load, and the runtime is turned off before any code fix instead of billing while it waits.

## Dispositions
- **Carried to Phase 15 housekeeping (all MINOR, none affects a gate item; owners in `final-report.md` section 5):**
  1. K18 findings 1 to 4 (spark-engineer);
  2. K22 finding 5b, `experiments/manifests/exp-b-burst.json:5` (experiment-engineer);
  3. cleanup.sh and a serverless Neptune writer, and its README wording (infra-engineer);
  4. K33: the error code missing when retries wrap the error, and two scaladocs (storage-engineer);
  5. K34: a full POST plus session token plus `%3A` self-test vector, AWS sources cited for the test values, the
     query-string sort, the bash 5.0 here-string note (infra-engineer);
  6. the StartLoaderJob 30 s read timeout is not configurable (storage-engineer);
  7. emulator support for the K29 prefix-list egress rule is unverified (infra-engineer).
- **Checked in Phase 15's first runtime window, before its first load:** `scripts/cleanup.sh --list-only` with the
  writer at db.r6g.large plans no writer update (it cannot run now: no writer exists); the four course alarms; the
  AP8 limits note in the smoke output.
- **Decided, no action:** the 38 Spark "No Partition Defined for Window" warnings stay (each follows a top-N cut of at
  most 4000 rows).

## Process notes and disclosures
- **The toggles-off deploy started before preflight 16 reported.** The human ran it early. The plan had been read
  line by line and approved first, and preflight 16's "drift" was that apply in progress, so nothing went wrong.
  From now on `deploy.sh` runs only after the preflight result.
- **K34's 403 access-log lines are not preserved:** the toggles-off destroyed the API Gateway log group. The root
  cause is recorded in `decisions.md`, and the fix is shown by the smoke going from 4 of 6 to 6 of 6.
- **Account-number exposures, in session transcripts only, none in any repository file:** run 8's logs bucket name
  (a masking miss on `s3n://`), an agent report at plan 10 (redacted in the archive), preflight 14's ECR listing.
- **Manual changes outside Terraform, disclosed:** K8 and K16 (read-only IAM on the operator user), K13 and the
  later manual EMR terminations.
- **Guard blocks:** reported by the agents and not worked around (`final-report.md` section 5).

## Next
- Phase 15 decisions D1 to D4 (`phase-15-plan-draft.md`) before its work order.
- The Part A merge, which waited for this gate.

**Accepted commit (as recorded in commit.txt):** 86d43a4b5bdd7639a067d2752d0dea25705c7ee0
