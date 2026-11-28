# Phase 15 — cost log

## L11 basis (the human, 2026-11-26)
"For L11, please measure project spend as the bill minus the Nov 21-22 accident, include tax (about 15%) when
comparing with the pre-tax estimates, and check it before every window."

- November bill (Cost Explorer, the human): $40.35 including $5.24 tax.
- Excluded: an accidental Neptune db.r8g.xlarge I/O-Optimized deploy on Nov 21-22, outside the project: $27.86 pre-tax,
  about $32.0 with tax (tax rate on this bill 5.24 / 35.11 = 14.9%). Nothing of it has run since (the human).
- Project spend posted for Nov 23-25: $7.25 pre-tax, about $8.3 with tax.
- Not yet posted: Phase 14's runtime window 2 (db.r6g.large and the rest), estimated $2.6 to $3.5 pre-tax
  (phase-14 cost-log.md), about $3.0 to $4.0 with tax.
- External API spend (Anthropic, Voyage) is not in the AWS bill; Phase 14's was cents. The human's figure for the
  project including both: about $10 to $12 of $25.

## Before window 1 (2026-11-26, orchestrator check)
- Project spend for the L11 test: $12 (the top of the human's range, so the unposted Phase 14 hours are covered).
- Window 1 estimate (pre-tax): EMR A about $0.55 (ceiling $2.00); runtime about 2 h on db.r6g.large with NAT and
  Fargate about $1.0; Voyage and a few queries about $0.1. Typical about $1.6, worst about $3.0. With tax: about
  $1.85 typical, about $3.45 worst.
- L11: $12 + $1.85 = $13.85 typical, $12 + $3.45 = $15.45 worst; both under $20. **Window 1 may start.**
## Window 1 actual (orchestrator estimate from the records, 2026-11-26; Cost Explorer to confirm)
- Timeline: failed plan-1 cluster 16:28-17:04Z (idle, auto-terminated); NAT 16:25-19:57Z; A's cluster 17:48Z to the
  runtime-on apply at about 18:55Z; runtime (Neptune db.r6g.large, api, NAT) 18:53-19:57Z (toggles-off deploy ended
  19:57:07Z).
- Pre-tax: EMR failed cluster 0.6 h x 3 x $0.24 = $0.43; A's cluster about 1.1 h x 3 x $0.24 = $0.80 (the runner's
  cost-inputs.json, $0.49, covers only the pipeline's 41 min); NAT 3.5 h x $0.05 = $0.18; Neptune 1.05 h x $0.3287 =
  $0.35; Fargate, API Gateway, CloudWatch, S3 about $0.05. Total about $1.8 pre-tax, about $2.1 with tax. Model calls
  about $0.02 (7 queries, tokens x price), Voyage about 367k tokens (cents).
- The failed first deploy (W1-K1) and the refused toggles-off-1 deploy cost about $0.6 of that (idle cluster + NAT).

## Window 2 estimate (orchestrator, 2026-11-26, before the L11 check with the posted bill)
- Manifest estimates (pre-tax): B-2core 0.83, B-4core 1.12, C 0.65, D 1.14, D-c100 0.98, E 0.79 (about 0.92 with the
  8 G + 8 T mix), F-api 0.30, F-worker 0.25. The earlier window-2 typical, including the runtime setup, the B load and
  the B embeds, was about $6.7 pre-tax; with E's new mix about $6.8 pre-tax, about $7.8 with tax.
- L11 arithmetic (with tax): before window 1 about $11.3-12.3 (posted $8.3 + unposted Phase 14 window 2 $3.0-4.0);
  + window 1 about $2.1 = about $13.4-14.4; + window 2 typical $7.8 = about $21.2-22.2: OVER $20 on the estimate.
  With the agreed cut order applied in advance (stop D at c50: -$0.98; drop worker F: -$0.25; fold the demo into the end
  of window 2), window 2 is about $5.6 pre-tax, about $6.4 with tax: total about $19.8-20.8, at the limit.
- So window 2 needs the posted bill before its L11 check; if the bill confirms the upper end, the human decides
  between the pre-applied cuts and a smaller window (the cut order says never cut the second B size, the 50k load or
  A6).
## L11 before window 2 with the posted bill (the human, 2026-11-27)
- Cost Explorer, usage only, pre-tax: Nov 23 $1.39, Nov 24 $5.00, Nov 25 $3.15, Nov 26 $1.98 = $11.53; with tax
  (about 15%) about $13.26. Excluded: the Nov 21-22 accident ($27.86 pre-tax).
- Nov 26 ($1.98) matches the window-1 estimate above (about $1.8 pre-tax) closely; Nov 25 ($3.15) is inside the
  Phase 14 window-2 range ($2.6-3.5).
- Window 2 with the cuts pre-applied: about $6.4 with tax. Total about $19.7: PASSES L11, margin about $0.35.
- With E's 2-repeat variant as the default (estimate $0.68 instead of $0.92), window 2 is about $0.27 lower with tax:
  total about $19.4, margin about $0.6.
- The human's decisions: the cuts stay; savings (a) tight runtime and (b) one-apply B-2core to B-4core are in; E uses
  exp-e-retrieval-modes-2rep unless the window is tracking under estimate when E starts (the orchestrator recommends
  one at that point, with the reason).
- Model spend (Anthropic prepaid balance, about $8.52) is not in the AWS bill; it is inside the window-2 estimate
  (manifest LLM lines).
## Window 2 tracking after the B-4core load (orchestrator, 2026-11-27 18:57Z; timestamps from the apply logs, not billed)
- B-2core cluster about 15:05Z to 16:15Z (3 nodes): about 1.2 h x 3 x $0.24 = about $0.86 (manifest 0.83).
- B-4core cluster about 16:15Z to 17:28Z (5 nodes, incl. the collection and runtime-plan wait): about 1.2 h x 5 x $0.24
  = about $1.44 (manifest 1.12): about +$0.3.
- Runtime on from about 17:26Z (Neptune db.r6g.large $0.3287/h, NAT, Fargate: about $0.43/h). The Neptune load took
  about 62 min (17:48:37Z-18:50:53Z) against about 30 min planned: about +0.5 h, about +$0.2.
- So far about +$0.5 to +$0.55 pre-tax over the estimate, about +$0.6 with tax. L11 projection with E-2rep: about
  $19.4 + $0.6 = about $20.0, at the limit, inside estimate noise; with the 4-repeat E about $20.3, over. E-2rep
  confirmed by the orchestrator's recommendation (the window is tracking over estimate). Checkpoint after C, before D.

## Cost checkpoint before D (orchestrator, 2026-11-27 19:40Z; bottom-up from timestamps, pre-tax unless stated)
- Spent so far (to about 19:35Z): EMR 2.30 (B-2core 0.86, B-4core 1.44); NAT during the EMR period 15:02Z-17:26Z
  about 0.12; runtime 17:26Z-19:35Z 2.15 h x $0.43 = 0.92; Fargate loader (about 1.1 h) and embed tasks about 0.15;
  Neptune I/O and storage, S3, S3 Vectors, DynamoDB, CloudWatch 0.1-0.5 (unknown; B's load was about 4x A's);
  model calls (smokes, E) about 0.25-0.3 (E's audit read pending); Voyage about 2.1M document tokens 0.1-0.4 (price
  basis and free tier not confirmed). About 4.3 (3.95-4.8).
- Remaining: C about 1 h of runtime 0.43 (no model call); D about 40 min 0.27 + model 0.70 (typical; E's measured
  per-query cost will refine it); F-api about 25 min 0.18 + model 0.24; demo about 0.08; toggles-off about 25 min
  0.18. About 2.1.
- Window 2 about 6.4 (6.0-6.9) pre-tax, about 7.35 (6.9-7.9) with tax, against the $6.4-with-tax estimate. E-2rep ran
  10.5 min instead of the 1 h its estimate assumed (about -0.35), so E is not the cause; the overrun is B-4core's
  idle wait, the long Neptune load, and items the estimate did not itemise (Fargate tasks, NAT during EMR, storage and
  I/O, Voyage document tokens).
- L11, two bases: (a) the recorded L11 definition, the AWS bill (model and Voyage usage excluded: about 1.5): window 2
  about 4.9 pre-tax, about 5.6 (5.2-6.2) with tax; L11 = 13.26 + 5.6 = about 18.9 (18.5-19.5): PASSES, margin about
  $1. (b) As the pre-window test was computed (manifest LLM lines inside the estimate): about 13.26 + 7.35 = about
  20.6 (20.2-21.2): OVER by about $0.2-1.2. The human decides the basis.
- Refinement from E's audit read (agent-report-experiment-engineer-exp-e2rep-collection.md, items 4-5): model spend in
  window 2 so far $0.2066 (E $0.2026, 1 smoke $0.0039), not the 0.25-0.3 assumed above. Measured mean per query: graph
  $0.0018, vector $0.0019, fused $0.0027 (G questions cost more: fused/G $0.0032). D's 280 requests at $0.0027-0.0032 =
  about $0.75-0.90 against the manifest's $0.70: about +0.05 to +0.20. Net change to the checkpoint about +0.0 to
  +0.15: basis (a) about 18.9-19.0, basis (b) about 20.6-20.8. Unchanged conclusion.
- The human chose basis (a) (decisions.md W2-C2). After D (agent-report-experiment-engineer-exp-d-collection.md): D's
  model spend $0.1159 (only 42 of 280 requests admitted), not $0.75-0.90; D's runtime 3.5 min, not 40. Window-2 model
  spend total $0.3225 (tracked separately, Anthropic prepaid). Neptune stopped 19:59Z for a 3 h break (about
  $0.07-0.10/h instead of $0.43/h). AWS-bill projection (basis a) after F-api, demo, restart and toggles-off: about
  18.8-19.2 with tax, still under $20.
- After the restart (2026-11-28): the break ran 19:59Z to 03:20Z, about 7.3 h instead of about 3.5 h. The extra
  about 3.8 h at about $0.07-0.10/h (NAT, api task, storage) is about +$0.27-0.38 pre-tax, about +$0.3-0.45 with tax.
  Basis (a) projection after F-api, demo and toggles-off: about 19.1-19.65 with tax, under $20, margin about
  $0.35-0.9. Each further hour with Neptune running costs about $0.43 pre-tax (about $0.50 with tax), so the margin
  covers about 1-2 h of slippage; the toggles-off plan follows the demo directly.
- Window 2 closed (2026-11-28): the toggles-off apply ended 04:45:04Z and nothing bills by the hour
  (agent-report-deploy-engineer-w2-post-toggles-off.md). The runtime after the break, from start-db-cluster at about
  03:10Z to 04:45Z, was about 1.6 h at about $0.43/h, about $0.68 pre-tax. The projection above assumed about 1 h
  (F-api, demo, toggles-off), and block C's recording added the rest. Basis (a) projection: about 19.4-19.95 with
  tax, under $20 on the estimate, with no margin left for another runtime window. Confirm with Cost Explorer once
  Nov 27-28 are posted; Anthropic spend for E, D, F-api, demo and block C is tracked separately (prepaid).
- Anthropic, tracked separately (not in L11 basis a): F-api $0.3254 for both attempts (audit tokens,
  agent-report-experiment-engineer-exp-f-api-collection.md Q6), against the manifest's $0.30. Window-2 model spend is
  now about $0.65 ($0.3225 to D, plus F-api) plus a few cents for the smokes, the demo and block C (about 6 queries at
  about $0.003). Check against the Anthropic console balance.
- (Earlier note, from the section above, kept in place: "Before window 2 the same test is repeated with the posted
  bill; window 2's estimate (pre-tax about $6.7 typical, higher worst case, capped in practice by the c50 gate and the
  human's Anthropic console limit) with tax about $7.7.")

## Phase 15 close: per-window summary (L11 evidence; orchestrator, 2026-11-28; billed amounts at the Phase 16 gate)
| Window | Billed total before it (the human) | Estimate | Recorded or projected | Turned off after it |
|---|---|---|---|---|
| 1 (2026-11-26) | about $12 project spend (L11 basis: bill minus the Nov 21-22 accident, with tax; top of the human's range) | about $1.85 typical, $3.45 worst, with tax | Nov 26 posted $1.98 pre-tax (about $2.3 with tax) | toggles-off p15-w1-toggles-off, 19:57Z: Neptune, api and worker services, NAT, EIP, EMR (W1-T2; 0 Neptune, NAT, EIP, EC2, ECS clusters or active EMR at 19:58Z) |
| 2 (2026-11-27 to 28) | Nov 23-26 posted $11.53 pre-tax, about $13.26 with tax | about $6.4 with tax, with the cut order (the c50 stop, no worker F, the demo at the end) | AWS-bill projection about 19.4-19.95 with tax in total, so window 2 is about $6.1-6.7 with tax | toggles-off p15-w2-toggles-off, apply ended 04:45:04Z: Neptune, api and worker services, the HTTP API, NAT, EIP; nothing bills by the hour (post-deploy check PASS) |
- Still billed after window 2, not hourly: S3 (8 buckets), S3 Vectors (1 bucket, 5 indexes), DynamoDB on demand (5
  tables), ECR images, CloudWatch logs (14-day retention), Secrets Manager (2 secrets). cleanup.sh is the human's
  decision (prompt.md L12 "Then").
- A10 (instructor) differs from the L11 basis: "$25 ceiling unchanged: AWS before credits plus all API costs". AWS
  pre-tax projection about 16.9-17.4 (19.4-19.95 with tax). Anthropic: window 1 about $0.02, window 2 about $0.65-0.7,
  plus earlier phases (the human's console). Voyage: window 2 about 2.1M document tokens plus queries, price basis not
  confirmed. That puts the A10 total around $18-19 pre-tax, or $20.5-21.5 counting AWS tax, under $25 on the estimate.
  Confirm with the bills and the provider consoles at the Phase 16 gate.
