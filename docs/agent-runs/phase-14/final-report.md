# Phase 14 — final report (orchestrator)

Phase 14, "Apply and deploy through human approval", 2026-11-23 to 2026-11-25. Every AWS write was the human's, in a
plain shell with the admin profile. Agents held only `scholarchain-ro`. Evidence: `decisions.md` (K1 to K34),
`human-approvals.md` (17 approvals), `cost-log.md`, the agent and review reports in this folder, and the deployment
report (`reports/deployments/2026-11-23-course.md`, copied here as `deployment-report-2026-11-23-course.md`).

Status: **the spec gate passes on every item, with notes below. The phase cost estimate exceeds the $9 bound.**
Stopped at the human gate.

## 1. Spec gate, item by item

| Gate item | Result | Evidence |
|---|---|---|
| Services are healthy and ready | PASS | Full smoke 2026-11-25T22:51:39Z: `/healthz` 200, `/readyz` 200 (smoke-record.json, read by deploy-engineer). ECS read-only at step 9: api desired 1, running 1, rollout COMPLETED; worker-service 0/0 COMPLETED (on-demand worker, by design); 0 standalone tasks (agent-report-deploy-engineer-step9-runtime-window-2.md). |
| Deployed image digests match the commit | PASS, with a note | The deployed image is tag `bc78a8f4c024` (commit bc78a8f, K33), digest `sha256:c12349c7fb6411ca7112d93ce447c9543bbcd9378800447993e06d47cb84b04f` in all three repositories; task definitions api:4 and worker-service:4 reference that tag (observed). package.sh built it at bc78a8f with a clean tree (local image ID c12349c7fb64; package record checked by the orchestrator, approval 16). Note: HEAD at the smoke run was 066ef74 (K34), a scripts-only change with no image or Terraform change; the image matches the last application commit, bc78a8f. |
| Smoke query returns an evidence-backed response using loaded sample data | PASS | Full smoke after K34, 6 of 6: check 3 query 200 with answerStatus=VERIFIED; check 4 evidence lookup 200; check 5 idempotent replay (Idempotent-Replayed=true); check 6 400 INVALID_JSON. The data is the AP7 run (section 2), loaded into Neptune with verification 12/12 counts equal and 0 failures, plus 500 K1 vectors. |
| No critical alarm remains active | PASS, with notes | At step 9 (runtime live): the four course alarms were not in ALARM. In ALARM: `Billing_Alarm` (account-level EstimatedCharges, threshold $5, left as it is by K5; not a course alarm) and the two ECS target-tracking AlarmLow scale-in alarms (normal on idle services; removed with the runtime). After the toggles-off the course alarms were not re-read (carried, section 5). |
| Deployment report is archived | PASS | `reports/deployments/2026-11-23-course.md` (deploy-engineer; in `.git/info/exclude`, so it goes in with the phase commit) and its copy `deployment-report-2026-11-23-course.md` here. The orchestrator checked the copy for 12-digit numbers and email addresses: 0 of each. |

Spec "before starting": each of the 17 plans was made by `plan.sh` at HEAD; the human verified the checksum,
account and Region, cost bound, and destroy and replacement lines before approving; the orchestrator recomputed
each sha256 and checked the action lines (`human-approvals.md`). Plan 12 (K30) was not approved and never applied.

## 2. The AP7 run (instructor condition A1)

- **Run:** run 8, `ap7-tier-small-8`, execution `pipeline-89712b4e3e39-20261124T233146Z`, at commit 89712b4.
  SUCCEEDED in 39 m 21 s (2026-11-24 23:31:46Z to 2026-11-25 00:11:07Z), pipeline exit 0.
- **Run ID:** `sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92` (path form
  `sc-run-v1-…6f92`). The Spark run manifest records
  metricVersion spark-metrics-v1, graphVersion spark-graph-v1, k-core 18 rounds.
- **EMR:** cluster `j-00709103MF0AHK3SW79T`, 1 primary and 2 core m5.xlarge plus 1 TASK node by managed scaling;
  terminated by the human right after the run; 0.901 h, 3.11 instance-hours, about $0.75 (estimate).
- **Exports:** 1043 files (1,044 objects, about 1.2 GB under `export/`); all 23 export invariants hold; 250,678
  author mentions exported; `notExported`: Topic and HAS_TOPIC (no rows in the dblp-only profile) and SUPPORTED_BY
  (needs TextChunk nodes). Rejects and counts per stage are in agent-report-deploy-engineer-run8-result.md.
- **Neptune load (db.r6g.large, K31):** vertices attempt 4 LOADED, 8,306,611 records; edges LOADED, 19,796,466
  records; verification 12/12 counts equal, 200 of 200 sampled edges, 0 failures. About 58 min (21:29 to 22:27Z,
  2026-11-25). Read by the orchestrator from the loader log group, bucket hosts masked.
- **Vectors (K1):** index `collaboration-community-v1`, 500 units embedded and written with `voyage-4-lite`, 0
  rejected, 117,882 tokens, 46 s. These 500 count toward Phase 15's 10,000 total.
- **DynamoDB run records:** the RunLedger holds the run's load stages (S3 and DynamoDB LOADED at attempt 1; Neptune
  vertices attempt 4, edges, verify LOADED). Not exported yet (section 6).
- Earlier attempts: runs 1 to 7 failed, were cancelled, or (run 7) succeeded without exports; each cause and fix is
  in decisions.md (K12 to K27).

## 3. Decisions and code changes in this phase

14 commits, each reviewed by code-reviewer before the human committed it:
459e821 (K6), 1e39520 (K9), 5bce77e (K11), eb0d885 (K14, K15), aedb1ea (K17), a57926a (K18), 3c83387 (K21),
2f899a8 (K22, K24), 89712b4 (K26, K27), cd85ede (K29), 11ecc73 (K30), 0c8921f (K31, K32), bc78a8f (K33),
066ef74 (K34).

The last runtime day (2026-11-25), in short:
- **K29:** the Neptune security group had no egress; the bulk loader could not reach S3. One HTTPS egress rule to
  the S3 gateway endpoint prefix list.
- **K30:** a provider perpetual replace diff on the Cloud Map service; suppressed with `ignore_changes`.
- **K31:** the bulk load ran out of memory on db.t4g.medium (FreeableMemory about 600 MB idle, 160 MB during the
  load). An allowlisted `neptune_instance_class` (db.t4g.medium or db.r6g.large) with a plan.sh flag; the load
  passed on db.r6g.large. **Phase 15 loads need db.r6g.large.**
- **K32 and K33:** `--confirm-no-neptune-job` lifts a reload block only when Neptune says the load ID is unknown:
  404 BulkLoadIdNotFoundException, or (K33, found live) HTTP 400 with the exact text "The load with id = <this ID>
  does not exist". Timeouts, network, auth and every other error still refuse.
- **K34:** curl 7.81 `--aws-sigv4` mis-signed paths with `%3A`, so smoke checks 3 and 4 got 403 from API Gateway.
  smoke-test.sh now signs with an in-script SigV4 signer, with an offline `--self-test`.
- **K28:** the instructor extended the deadline to Mon Nov 30, 8:00 PM CST. Phase 15 plans at the two approved
  scales without the cuts made for a Wednesday deadline, within the $25 total, aiming to be submission-ready by Sat
  Nov 28 with a fresh-clone build check in Phase 17. Draft: `phase-15-plan-draft.md` (open decisions D1 to D4).

## 4. Cost

- Bound: $3 (AP11), raised to $5 (K19) and then to $9 (K25) by the human.
- Estimate at the close (cost-log.md, not billed): about **$9.5 to $10.5**, so **about $0.5 to $1.5 over the $9
  bound**. Runtime window 2 ran about 5.8 h instead of the planned 3 h (K33 and K34 found live, with Neptune
  db.r6g.large billing during the fixes), and the bulk load's Neptune I/O was never estimated (about $0.2 to $1.0).
- External API spend (counts only; the human prices them): Voyage 117,882 tokens; two smoke-test model calls on
  2026-11-25, plus the earlier ones in cost-log.md.
- The billed total after the phase is not yet measured. Phase 15 has correspondingly less than the $25 minus $9.5
  the draft assumed.

## 5. Findings and carried items, with owners

Open code findings (all MINOR, none affects a gate item):
| # | Owner | Item | Source |
|---|---|---|---|
| 1 | spark-engineer | K18 findings 1 to 4 (vacuous "distinct run ID" assertion; bare NoSuchElementException paths in Inputs.identity; untested cache input forms; README `""` no-cache encoding). The human: fix 1 and 4 at the gate. | review-report-k18.md |
| 2 | experiment-engineer | K22 finding 5b, `experiments/manifests/exp-b-burst.json:5` | review-report-k22.md |
| 3 | infra-engineer | cleanup.sh does not carry a serverless Neptune writer (`neptune_capacity_mode`); README wording | review-report-k31-k32-rereview.md |
| 4 | storage-engineer | K33: the error code is missing from the refusal text when retries wrap the error; Graph.scala scaladoc "is exactly"; stale LoadService.resolveJob scaladoc | review-report-k33.md |
| 5 | infra-engineer | K34: self-test lacks a full POST + session-token + `%3A` vector; comments cite the orchestrator's recollection instead of the AWS sources; query-string sort by name; here-string temp file on bash 5.0 or older | review-report-k34.md |
| 6 | storage-engineer | The StartLoaderJob 30 s read timeout is not configurable | agent-report-storage-engineer-k29-loader-rerun.md |
| 7 | infra-engineer | Emulator support for the K29 prefix-list egress rule is unverified | review-report-k29.md |

Verification the human runs before Phase 15:
- `scripts/cleanup.sh --list-only` with a writer at db.r6g.large: the change plan must show no writer update (the
  K31 state-read path is untested on real state).
- Read the four course alarms after the toggles-off (not read; their resources are gone, so INSUFFICIENT_DATA is
  expected).
- The AP8 limits note (no stale vectors excluded) was not read by the orchestrator from the passing smoke output.

Decided, no action: the 38 Spark "No Partition Defined for Window" warnings stay (each follows a top-N cut, at most
4000 rows; agent-report-spark-engineer-window-audit.md). A configured k-core round cap was not chosen (K22).

Process items and disclosures:
- **Account-number exposures in session transcripts, none in repository files:** run 8's logs bucket name (a masking
  sed missed `s3n://`); an agent report's account number at plan 10 (redacted in the archive); preflight 14's ECR
  listing (the CDK assets repository name). The deployment report names two API Gateway APIs of other projects
  (names and creation dates only); the human may redact them before the phase commit.
- **Preflight 16 ran during the toggles-off deploy:** the human started the deploy before the preflight result. The
  orchestrator's plan checks (approval 17) had passed before. The agent's "drift" was that apply in progress.
- **K34's 403 access-log lines are not preserved:** the toggles-off destroyed `/scholarchain-course/apigw`.
- **Manual changes outside Terraform, disclosed:** K8 and K16 (read-only IAM on the operator user), K13 and the later
  manual EMR terminations.
- **Guard blocks (not worked around):** X1 several times (heredocs with backticks or `$`, `$((`, a jq loop with `$(`,
  a grep with `(^|`); M1 twice (a status command and a storage-engineer `ls` that named the test marker); W3 (a memory
  write outside the repository). Each was rerun in a plain form or with the Read tool, or dropped.
- **sbt in this sandbox:** XDG_RUNTIME_DIR must be a short path; the memory reaper killed some background runs; one
  run at a time.

## 6. What was left running

- **Nothing of the runtime or analytics toggles.** Toggles-off plan p14-toggles-off-17 (0/0/31) applied by the
  human 23:05:52 to 23:16:17Z, deploy record PASS, smoke NOT-APPLICABLE. deploy-engineer verified read-only: 0 ECS
  clusters, 0 Neptune clusters, instances or snapshots, 0 NAT gateways available, 0 project EIPs, 0 active EMR
  clusters, 0 ScholarChain APIs (agent-report-deploy-engineer-toggles-off-17-verify.md). K3 holds: nothing is kept on
  for Phase 15.
- **The base stack stays, as designed:** 8 S3 buckets and 5 DynamoDB tables (counts), the 3 ECR repositories, the 2
  secrets (not scheduled for deletion), S3 Vectors, KMS, the VPC with its endpoints, CloudTrail and the budget. The
  loaded run's exports and the 500 vectors stay in S3 and S3 Vectors.

## 7. Evidence still to archive (the human)

`archive-evidence.sh` refuses inside an agent session. Run it in the plain shell (read-only AWS calls; it redacts the
account number and fails if any remains):
```bash
cd ~/scholarchain
AWS_PROFILE=scholarchain-ro bash scripts/archive-evidence.sh --phase 14 --label phase-14-close \
  --records-dir /tmp/claude-1001/phase-14-records --plans-dir /tmp/claude-1001/phase-14-plans \
  --cloudwatch --start 2026-11-25T17:27:00Z --end 2026-11-25T23:17:00Z --export-dynamodb
```
- It copies the plan records and texts (never .tfplan), package, deploy, pipeline and smoke records, the CloudWatch
  metrics for runtime window 2, and the RunLedger and EvidenceBundle rows (needed for grading; run before any
  cleanup). The orchestrator checked the 18 plan texts: 0 email addresses.
- It does not copy the deploy stdout logs unless given with `--include`; they hold ARNs with the account number,
  which the script redacts.
- Then the human reviews this report, writes `human-gate.md` and `commit.txt`, and commits the phase (this folder
  and reports/deployments/ are in .git/info/exclude until then).
