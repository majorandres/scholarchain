# Phase 14 — cost log

Cost bound for this phase: $3 (AP11), raised to $5 by the human on 2026-11-24 (decision K19), then to
$7 on 2026-11-24 after run 6 (decision K23), then to **$9** on 2026-11-24 for run 7's worst-case 3 h
(decision K25). Course ceiling: $25, AWS before credits plus all API costs
(instructor condition A10).

## Baseline before step 1 (reported by the human, 2026-11-23)
Cost Explorer, November 2026 to date (2026-11-01 to 2026-11-24, UnblendedCost, account-wide):

| Measure | Amount |
|---|---|
| Billed total, before credits | $32.07 |
| Billed total, after credits | $32.07 |
| Of which Neptune, an unrelated personal project (its cluster is deleted) | $27.86 |
| Of which tax, mostly from that unrelated project | $4.18 |
| Of which S3, ScholarChain (bootstrap state bucket) | $0.03 |

- **Baseline: $32.07.** Phase 14's AWS cost is the change from this figure (decision K3).
- The unrelated charge is stated in one line in the deployment report and the final report, and is
  excluded from the course total.
- No Neptune cluster or snapshot exists. No CloudTrail trail exists, so the course trail is the
  account's first and free (Phase 12 I-9).

## Estimate (before the run)
About $1.4 to $2.2 (`orchestrator-notes.md`, "Cost"). With K3 (runtime off right after the smoke gate,
nothing kept on for Phase 15), the runtime window is about 2 h, about $0.4.

## Toggles and windows
| Step | Toggle state | On at (UTC) | Off at (UTC) | Estimated cost |
|---|---|---|---|---|
| 1 base stack (p14-base) | both off | 2026-11-23 20:06:50 (apply 20:04:53 to 20:06:50) | stays (base) | about $0 per hour; Secrets Manager $0.80 per month for 2 secrets, pennies of S3 and CloudWatch |
| 2 failed analytics-on apply (p14-ap7-analytics-on, K9; apply 20:31:57 to 20:34:08) | partial: EMR security configuration, Elastic IP, NAT gateway and app egress route created; no EMR cluster (RunJobFlow rejected), no scaling policy | NAT available from 2026-11-23 20:32:09 | at the next plan or the toggles-off plan | about $0.05 per hour (NAT $0.045 plus public IPv4 $0.005); no EMR charge |
| 2b failed analytics-on apply (p14-ap7-analytics-on-2, K10) | cluster created, then TERMINATED_WITH_ERRORS (service role lacks EC2 permissions); no instances launched | time pending | n/a (terminated) | EMR: none expected (no instance launched); NAT continues at about $0.05 per hour |
| 3 analytics on (p14-ap7-analytics-on-3), run `ap7-tier-small-1` FAILED (K12) | EMR cluster `j-075061527YC3SAC0YT6J`: 1 primary and 2 core, m5.xlarge | created 2026-11-23 20:52:55.9, ready 20:57:41.9 | terminated by the human (K13) 21:28:57.5; 0.600 h | about $0.43 at $0.72 per hour (estimate, not billed) |
| 4 analytics on (p14-ap7-analytics-on-4), run `ap7-tier-small-2` FAILED at ER (K17) | EMR cluster `j-0040799MIPST95NE4F5`: 1 primary and 2 core, m5.xlarge | created 2026-11-23 21:47:51.3, ready 21:52:38.5 | TERMINATED by the idle auto-termination policy (1800 s) at 22:43:44.5; 0.931 h (about 0.5 h idle after the 22:12 failure) | about $0.67 at $0.72 per hour (estimate, not billed) |
| 5 analytics on (p14-ap7-analytics-on-5), run `ap7-tier-small-3` | EMR cluster `j-029330611UKGM3EJPCIQ`: 1 primary and 2 core, m5.xlarge | created 2026-11-24 01:02:14, ready 01:07:02 | TERMINATED by the human (USER_REQUEST) at 2026-11-24 01:32:11.7; 0.50 h from creation (0.42 h from ready) | about $0.36 for 0.50 h (estimate, not billed) |
| 6 analytics on (p14-ap7-analytics-on-6), run `ap7-tier-small-4` | EMR cluster `j-07263152U8FLAT14MBPH`: 1 primary and 2 core, m5.xlarge | created 2026-11-24 02:19:31.5, ready 02:24:20.1 | TERMINATED by the human during the run (K20, USER_REQUEST) at 2026-11-24 02:36:23.2; 0.28 h from creation | about $0.20 for 0.28 h (estimate, not billed) |
| 7 analytics on (p14-ap7-analytics-on-7), run `ap7-tier-small-5` FAILED at Spark load (K21) | EMR cluster `j-00192681NMHWK931VINO`: 1 primary and 2 core, m5.xlarge | created 2026-11-24 02:42:59.7, ready 02:47:48.1 | TERMINATED by the human (USER_REQUEST) after the pipeline exited, at 03:12:12.3; 0.487 h from creation | about $0.35 for 0.487 h (estimate, not billed) |
| 8 analytics on (p14-ap7-analytics-on-8), run `ap7-tier-small-6` | EMR cluster `j-07482151A3V1VIUL16XD`: 1 primary and 2 core, m5.xlarge, plus 1 TASK m5.xlarge added by managed scaling during the run (inside the plan's cap of 1 plus 4) | created 2026-11-24 05:21:27.7, ready 05:26:15.5 | TERMINATED by the human (USER_REQUEST) after the pipeline exited, at 07:02:13.1; 1.679 h from creation. Instances (list-instances): 3 for 1.659 h each, TASK for 1.079 h (05:42:52 to 06:47:36); 6.06 instance-hours | about $1.45 (6.06 instance-hours at $0.24, estimate, not billed; deploy-engineer preflight 9) |
| 9 analytics on (p14-ap7-analytics-on-9), run `ap7-tier-small-7` SUCCEEDED | EMR cluster `j-01516653US0PWGNTJM53`: 1 primary and 2 core, m5.xlarge, plus 1 TASK m5.xlarge by managed scaling (16:47:54 to 17:12:46) | created 2026-11-24 16:19:25.7, ready 16:24:10.9 | TERMINATED by the human (USER_REQUEST, confirmed by the human) after pipeline exit=0, at 17:21:16.8, about 12 min after the last step; 1.031 h from creation; 3.45 instance-hours | about $0.83 (3.45 instance-hours at $0.24, estimate, not billed) |

Run 8 (p14-ap7-analytics-on-11, `ap7-tier-small-8`, SUCCEEDED):
- **Cluster:** EMR cluster `j-00709103MF0AHK3SW79T`, 1 primary and 2 core m5.xlarge, plus 1 TASK node added by
  managed scaling (23:46:23 to 00:14:21).
- **Times:** created 2026-11-24 23:22:52.6, ready 23:27:12.4. The human terminated it (USER_REQUEST) right after
  pipeline exit=0; it ended at 2026-11-25 00:16:56.7. That is 0.901 h from creation, and 3.11 instance-hours.
- **Cost:** about $0.75 (3.11 instance-hours at $0.24; estimate, not billed).

Running total after run 8 (estimates, 2026-11-25 about 00:30Z): about **$6.4 of the $9 bound**. That is $5.6
before run 8, plus run 8's cluster at $0.75, plus about 1 h of NAT. NAT is still on at about $0.05/h.

Runtime window 1 (2026-11-25, plans 10 and 13, then toggles-off plan 14):
- **Times:** the plan-10 deploy started at 00:45:55Z and created Neptune, ECS and the API. The plan-13 deploy ran
  01:51:43 to 01:55:22Z. The toggles-off deploy ran 02:31:05 to 02:42:28Z (PASS, 31 destroyed). That is a runtime
  window of about 1.95 h.
- **What ran:** Neptune db.t4g.medium (one writer); the api Fargate task; three loader tasks (load attempt 1 and the
  K31 attempts 2 and 3); the API Gateway; and the NAT gateway with its EIP (on since run 8; it left with the
  toggles-off).
- **Estimate, not billed:**
  - Neptune instance: 1.95 h at $0.0930 is about $0.18.
  - T4g CPU credits at $0.15 per vCPU-hour while the two loads ran at about 98% CPU: about $0.05 to $0.10.
  - Neptune storage and I/O for the partial loads: about $0.05 to $0.10.
  - Fargate (api plus loader tasks): about $0.10.
  - NAT and EIP from about 00:30Z to 02:42Z: about $0.11.
  - API Gateway: negligible.
  - In all, about **$0.5 to $0.6**.
- No EMR cluster ran. Nothing is left on: no NAT, no Neptune, no ECS.

Running total after runtime window 1 (estimates, 2026-11-25 about 02:45Z): about **$6.9 to $7.0 of the $9 bound**.
That is $6.4 after run 8 plus about $0.55. The billed delta is not yet measured.

Runtime window 2 (2026-11-25, plans 15 and 16, then toggles-off plan 17):
- **Times (deploy records):** the plan-15 deploy ran 17:27:33 to 17:42:06Z and created Neptune (db.r6g.large), the
  NAT gateway and EIP, ECS and the API (DEPLOYED-SMOKE-FAILED, the expected /readyz 503 on an empty graph). The
  plan-16 deploy (K33 image) started 21:20:25Z. The toggles-off deploy ran 23:05:52 to 23:16:17Z (PASS, 31
  destroyed). That is a runtime window of about **5.8 h**, against the overnight estimate of about 3 h: K33 (attempt
  4 refused at 17:48Z; fix, review, package, plan 16 and redeploy until about 21:29Z) added about 3.7 h, and K34
  about 0.5 h.
- **What ran:** Neptune db.r6g.large (one writer); the api Fargate task; one refused loader task (17:48Z) and the
  successful loader task (21:29 to 22:27Z, about 58 min: vertices 8,306,611 and edges 19,796,466 records,
  verification 12/12, 0 failures); the K1 worker embedding task (46 s); the API Gateway; the NAT gateway and EIP.
- **Estimate, not billed:**
  - Neptune instance: about 5.7 h at $0.3287 is about **$1.87**.
  - Neptune I/O and storage for the bulk load: unmeasured. At $0.20 per million I/O requests, a load writing a few
    GB is on the order of a few million I/Os; about **$0.2 to $1.0** (wide; the billed figure decides). Storage for
    a few GB over hours is pennies.
  - NAT and EIP: 5.8 h at about $0.05 is about **$0.29**.
  - Fargate (api for 5.6 h, the loader for about 1 h, the worker briefly): about **$0.2 to $0.3**.
  - API Gateway and CloudWatch: negligible.
  - In all, about **$2.6 to $3.5**.
- Nothing is left on: no Neptune, no NAT, no ECS, no API (toggles-off record PASS; deploy-engineer's closing
  verification in agent-report-deploy-engineer-toggles-off-17-verify.md).

Running total after runtime window 2 (estimates, 2026-11-25 about 23:20Z): about **$9.5 to $10.5 against the $9
bound (K25)**. That is about $6.95 after window 1 plus about $2.6 to $3.5. **The estimate exceeds the bound by
about $0.5 to $1.5.** Causes: the window ran about 5.8 h instead of about 3 h (K33 and K34 were found live, with
Neptune db.r6g.large billing during the fixes, which the human chose over a toggles-off and a second cold start),
and the Neptune I/O of the bulk load was never estimated. Phase 15 inherits less than the $25 minus $9.5 that
phase-15-plan-draft.md assumed; the draft's Neptune windows should be costed at the measured 58-min load plus
fixed overheads, and the billed total (below) replaces these estimates when it is measured.

Neptune prices, us-east-1, on-demand, from the AWS Price List bulk file for Amazon Neptune
(https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonNeptune/current/us-east-1/index.json, publicationDate
2026-09-11T12:44:56Z; read by the orchestrator from the fetched copy):

| Item | Standard storage | I/O-Optimized | SKU (Standard) |
|---|---|---|---|
| db.t4g.medium | $0.0930 per hour | $0.125 per hour | CH3E3XZENXTF7AHY |
| db.r6g.large | **$0.3287 per hour** | $0.443 per hour | RVRXTXGRCHV39AZZ |
| db.r6g.xlarge | $0.6574 per hour | $0.887 per hour | W38MRFKT79RH7B3Y |
| db.r5.large | $0.348 per hour | n/a | 77XZSBWY6ZNKFUCD |
| Serverless | $0.1608 per NCU-hour | (not read) | SF9ZZCJF4JWET3V5 |
| T4g CPU credits | $0.15 per vCPU-hour | | HHNN6DNEKSZWXSB6 |

- The Neptune pricing page's us-east-1 examples give storage at $0.10 per GB-month and I/O at $0.20 per million
  requests for Standard (https://aws.amazon.com/neptune/pricing/).
- Corrections: earlier estimates used about $0.07 per hour for db.t4g.medium (it is $0.093) and about $0.29 per hour
  for db.r6g.large (it is $0.3287).
- Tomorrow's load window on db.r6g.large: about 3 h of runtime (deploy, load, embedding, smoke, toggles off). That is
  Neptune about $1.0, plus NAT, Fargate and I/O about $0.4, so about **$1.4**. The phase would then end at about
  $8.3 to $8.5 of the $9 bound.

Running total before run 8 (estimates, 2026-11-24 about 23:20Z):
- **Total so far:** about **$5.6 of the $9 bound**: $5.36 after run 7, plus NAT since 18:00Z (about 5.3 h at $0.05,
  about $0.27).
- **Run 8 expected:** about 1 h of cluster time, about $0.8 to $1.0.
- **Run 8 worst case:** the 12600 s wait, about 3.6 h with startup, at $0.96/h (with one TASK node) is about
  $3.5. That brings the phase to about $9.1. With the 30-minute idle, add about $0.5. At the managed-scaling cap
  ($1.20/h), it is about $9.9. The worst case therefore slightly exceeds the bound. This was disclosed to the
  human before run 8.

Running total after run 7 (estimates, 2026-11-24 about 18:00Z): EMR runs 1 to 7 about $4.29; NAT and EIP since
20:32:09Z about $1.07 (21.5 h at $0.05); about **$5.36 of the $9 bound** (K25). The runtime window (Neptune,
api, NAT) is about $0.17 to $0.19 per hour, up to about $0.47 per hour during a Neptune bulk load
(infra-engineer's estimate).

Running total before run 7 (estimates, 2026-11-24 16:14Z): EMR runs 1 to 5 about $2.01, run 6 about $1.45,
so about $3.46; NAT and EIP since 20:32:09Z about $0.99 (19.7 h at $0.05); about **$4.45 of the $9 bound**
(K25). The orchestrator's morning figure of $3.7 to $4.1 was too low: it used a 1-hour run 6 and left out
the overnight NAT hours. Run 7 worst case: about 3 h on the cluster at $0.72 to $0.96 per hour, about $2.2 to
$2.9, plus NAT; the runtime window afterwards about $0.40. That brings the phase to about $7.5 at worst.

Running total before run 6 (estimates, 2026-11-24 05:17Z): EMR for runs 1 to 5 about $2.01 (2.80 h at $0.72
per hour, from creation); NAT and EIP since 20:32:09Z about $0.44 (8.75 h); about **$2.45 of the $5 bound**.
Run 6 at about $0.45 and the runtime window at about $0.40 would bring it to about $3.30.

Running total after run 3 (estimates): EMR about $1.41 (runs 1 to 3), NAT and EIP since 20:32:09Z about
$0.25 (5 h by 01:30Z, still up), so about $1.66 of the $3 bound. Run 4 (full, with Spark) about $0.85 and
the runtime window about $0.40 would bring it to about $2.90, plus NAT while the K18 fix is prepared.

Phase spend so far (estimates): NAT and EIP since 20:32:09Z at about $0.05 per hour (still up); EMR
about $0.43 for run 1 and about $0.67 for run 2, about $1.10. The two failed applies launched no EMR
instances. Lesson for run 3: the human terminates the cluster as soon as the run ends (saves the 30 idle
minutes, about $0.36).

EMR price after K9 (estimates from memory, I-6): m5.xlarge node EC2 $0.192 plus EMR fee $0.048 = $0.24
per hour; 3 nodes (1 primary, 2 core) about $0.72 per hour, about $0.83 per hour with the NAT and EBS;
at the managed-scaling cap (1 primary plus 4) about $1.20 per hour for EMR. Revised phase estimate: EMR
window 1.5 to 2 h about $1.25 to $1.66, runtime window about $0.4, plus the NAT hours while waiting for
the fix: about $1.7 to $2.2, still under the $3 bound but with less margin.

## Billed total after the phase
Not yet measured.

## External API spend
| Call | Count | Tokens | Cost |
|---|---|---|---|
| Voyage embedding, K1 (collaboration-community-v1, 2026-11-25 22:34Z) | 500 units | 117,882 | not priced here (the human's Voyage dashboard) |
| Anthropic, full smoke check 3 (default question), 2026-11-25 | 2 runs: the K34-failing run (query completed; polls 403) and the passing run (VERIFIED); check 5 replays are idempotent | not measured | not priced here (the human's Anthropic console) |
