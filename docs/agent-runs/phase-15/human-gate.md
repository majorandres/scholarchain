# Phase 15 — Human gate (2026-11-28)


**Decision: ACCEPTED, with instructor condition A10 recorded as NOT MET on the strict basis.** Phase 15 (run
the data pipeline and elasticity experiments) passes the gate:
- decisions: `decisions.md` (planning, W1-*, W2-*, C1 and G1);
- approvals: `human-approvals.md`;
- the orchestrator's account: `final-report.md`;
- the results summary: `experiments/results/phase-15/summary.md`.
The accepted commit is in `commit.txt`.

## What the human checked
- **Every applied plan:** before each approval, the plan's sha256, commit, clean tree, counts and every create,
  change, replace and destroy line. The orchestrator recomputed each sha256 and checked the action lines, and
  deploy-engineer ran a read-only preflight before every deploy (`human-approvals.md`, W1-* and W2-*). The last plan,
  p15-w2-toggles-off: 31 destroys, 0 creates, updates or replaces, no S3, DynamoDB, SQS or ECR destroy.
- **The runs:** each experiment's exit code and run folder, reported at the time:
  - A;
  - B 2-core and B 4-core;
  - C (both runs, with the manual purge disclosed);
  - D;
  - E-2rep;
  - F-api (both attempts).
  The B-4core load and verification (12/12, 200/200 edges) and the embeds were checked the same way.
- **The live demonstration:** block C was recorded on the live stack before the toggles-off: the first live Neptune
  graph read, an async query (8/8 claims VERIFIED), the evidence and explain endpoints, deployed resources, and the
  state inventory. Block A was recorded locally on 2026-11-28: `sbt check` passed (534, 201 and 375 tests, 0 failed, 18 min 43 s) and `Q15ModelOutputSpec` passed 16 of 16.
- **Nothing left running:** the post-deploy check after the toggles-off (04:45Z) found nothing billing by the hour.
- **The results summary:** code-reviewer's REQUEST_CHANGES, the one repair round, then APPROVE (`review-report.md`,
  `review-report-2.md`). The human saved the reviewed text and verified `SHA256SUMS` (covers `derived/` only) with
  `sha256sum -c` (12 of 12 OK).
- **What is committed:** `evidence/p15-w1`, `p15-w1-records`, `p15-w2`, `p15-w2-records` and `p15-demo` were made by
  `archive-evidence.sh` (each exit 0, RESULT PASS, no LEAK line). Before the commit, every file in this folder, the
  evidence, `docs/incidents/` and `experiments/results/phase-15/` was scanned for email addresses, account numbers and
  keys: no email address, no key and no real account number; the only 12-digit values are the placeholders 000000000000 and 123456789012.

## What is accepted
- **Experiments run:** A (10k), B on two fixed EMR sizes (about 50k), the B load and vectors, C, D (c1, c10, c50),
  E-2rep and F-api (the incident record `docs/incidents/2026-11-28-f-api-task-stop.md`). The run IDs and the results
  are in `final-report.md` section 1 and the summary.
- **Not run, by decision:** D at c100, the worker F (exp-f-failure-recovery) and the 4-repeat E (the cut order, and
  E-2rep).
- **Code (already committed, each reviewed before the human committed it):**
  - 3a15d71 (prep);
  - 403cf38 (W1-K1);
  - ec167a2 (window-2 prep);
  - 60cd923 (the C runner fix, with its regression test);
  - the approvedCommit records ce13354, fbe11ac and 69d41a6.
- **In this close commit:**
  - this folder;
  - the evidence;
  - `docs/demo-script.md` item 21;
  - `docs/incidents/2026-11-28-f-api-task-stop.md`;
  - `experiments/results/phase-15/`;
  - `experiments/scripts/derive_phase15_tables.py` and `experiments/tests/test_derive_phase15_tables.py`.
- **The stated deviation:** raw files are linked at their archive paths (`evidence/<label>/experiments/...`) and not
  copied into `experiments/results/phase-15/`, because the archive is the redaction path (L14). Accepted (G1).

## Instructor conditions
- A1 to A11 one by one: the summary's section 13 and `final-report.md` section 5. A6: met in substance; the B
  manifests' literal `configurationHash` rule cannot match by construction, and this is stated.
- **A10, NOT MET on the strict basis.** The ceiling is $25 for "AWS before credits plus all API costs". The November
  AWS bill is about $50.80 with tax. That includes the Nov 21-22 accident, an accidental Neptune db.r8g.xlarge
  I/O-Optimized deploy outside the project: $27.86 pre-tax. Project-only, the AWS figure is about $18.8 with tax, with
  model and Voyage spend on top. The project's own cost rule (L11) leaves the accident out. The instructor has not
  agreed to that exclusion, and this record does not claim so.

## Cost
- Window 1: estimate about $1.85 with tax; Nov 26 posted $1.98 pre-tax.
- Window 2: estimate about $6.4 with tax; projection about $6.1-6.7 with tax. The overrun came from:
  - the B-4core cluster's idle wait;
  - the 62-minute Neptune load;
  - a 7.3 h break with Neptune stopped instead of 3.5 h;
  - the block C recording.
- The billed amounts replace the estimates in `cost-log.md` once Nov 27-28 are posted (L11, Phase 16).

## Dispositions
- **Held:** `cleanup.sh` and the before and after inventories (G1). The stores stay (S3, S3 Vectors, DynamoDB, ECR,
  the secrets); nothing bills by the hour.
- **Phase 17, one documentation pass with Edit (G1):** review-report-2.md N1 to N4; the summary's A10 row updated to
  this decision; the three README citations in the incident record; the demo-script items.
- **Phase 17 known limits, no code change before submission (W2-X):**
  - graceful shutdown (service-engineer);
  - the colon-path signing in async-probe.sh, the gate block in runner.log, and queue-scaling.sh's one-attempt reads
    (experiment-engineer);
  - an explicit ECS stopTimeout, if wanted (infra-engineer);
  - dead-letter behaviour not shown.
  `final-report.md` section 7 has the file:line references.
- **Closed:**
  - the KMS question: AWS-managed keys, threat-model.md:230, decision T5;
  - the runtime-on DEPLOYED-SMOKE-FAILED: the deploy's own smoke ran before the load.

## Process notes and disclosures
- **Manual interventions, disclosed:**
  - the C queue purge by hand at about 19:51Z;
  - Neptune stopped (19:59Z) and started (about 03:10Z) outside Terraform for the break;
  - the F-api task stop, the planned safe failure.
- **Shell writes against "Files change only through Write or Edit":** one by the orchestrator (a cost-log.md
  section) and one by experiment-engineer (an edit of its own script). Both are disclosed in decisions.md C1.
- **Harness refusal:** the subagent write of `summary.md` was refused, not worked around, and saved by the human.
- **Guard blocks:** reported by the agents and not worked around. The new false blocks are listed for
  factory-engineer in `final-report.md` section 7.

## Next
- Phase 16 (evaluation and the billed totals), then Phase 17 (documentation, demonstration video, final report).
- Record the accepted commit in `commit.txt` after the close commit.
