# Phase 15 plan draft (orchestrator, 2026-11-25, overnight)

Draft for the human, made at the end of Phase 14. It is not a decision. The Phase 15 work order is
`docs/agent-runs/phase-15/prompt.md` (L1 to L14). The inputs are: K28 (the deadline moves to Mon Nov 30, 8:00 PM
CST; aim to be submission-ready Sat Nov 28; no Wednesday cuts; $25 total), instructor conditions A1 to A11
(`docs/agent-runs/instructor-approval-2026-11-19.md`), and the Phase 14 evidence (run 8, K29 to K32, the cost log).

## 1. Open decisions to settle before Phase 15 starts
These change cost, data or the instructor's conditions, so per the Phase 15 prompt they stop for the human.

**D1. What are "10k" and "50k" in this repository?**
- The repository has three measured DBLP tiers (datasets/dataset-manifest.yaml:119-121):
  - tier-small: 56,345 works (2024);
  - tier-main: 101,934 works (2023 to 2024);
  - tier-large: 394,713 works (2010 to 2024).
- There is no ~10k slice. Phase 14's orchestrator notes record that "small" (56k) is already bigger than the
  instructor's ~10k.
- Options:
  - (a) dataset-engineer cuts a new ~10k tier from the same 2024 snapshot (a dataset-manifest entry, a
    `make_dblp_subsets.py --write` cut, an upload by the human), and tier-small (56,345) serves as the "~50k" scale.
    This has the least change for A6, because run 8 already measured tier-small.
  - (b) Use tier-small as the smaller scale and tier-main as the larger one. This departs from the approved
    10k/50k and would need the instructor's agreement.
- **Recommendation: (a).** The "50k" runs are tier-small, and they are known to finish in about 40 min on 3 to 4 m5.xlarge
  nodes.

**D2. Enrichment coverage (A4).**
- Both scales must report coverage per source (OpenAlex, Crossref, ORCID) per run (L3, A4).
- Phase 14 ran the dblp-only profile, which has no enrichment.
- The enriched profile accepts only tier-main (the exp-b manifest says so).
- So the 10k and 56k runs either:
  - get enriched slices (dataset-engineer joins enrichment data for those slices, and infra-engineer lets the enriched
    profile accept them), or
  - run dblp-only, with A4 reported as "coverage 0 by design at these scales; enrichment measured on tier-main in
    Phase N" (only if such a run exists).
- This is the largest open item: it decides how much dataset and infra work comes before window 1. **The human
  decides.**

**D3. Fixed EMR sizes for A6.**
- A6 needs two fixed sizes with no managed scaling: for example 1 primary plus 2 core, and 1 primary plus 4 core.
- The committed exp-b manifest is out of date. It uses managed scaling from 2 to 4, tier-main, and m5.large nodes,
  which were rejected in K9. Its comparison rule also differs from A6.
- To fix:
  - experiment-engineer rewrites the manifest (L2: the human commits it with the reason);
  - infra-engineer adds an allowlisted way to pin the core count, for example `plan.sh --emr-core-nodes 2|4`. That
    sets managed scaling min equal to max, or removes the policy, and is written into the signed record like K31.
  - Each size is a separate analytics-on plan and apply.
- exp-a has the same m5.large and tier-small text, so it also needs updating for D1.

**D4. Run IDs of the two A6 runs.**
- The two runs have the same input, jar and configuration. If the Spark graph run ID depends only on those, the
  second run would collide with the first under `graph/run=<id>/`.
- The `--run-label` probably separates them, since a failed export is recovered with a new label (K27). spark-engineer
  confirms this read-only before window 2.

## 2. Neptune: loads and class
- **db.t4g.medium can't bulk-load any of these graphs** (K31 evidence): about 600 MB was free at idle, and the load
  ran out of memory within a minute at tier-small.
- **Every load uses db.r6g.large:** 16 GiB, $0.3287 per hour (AWS Price List, us-east-1; cost-log.md). r6g is not
  burstable, so there is no T4g surcharge.
- **One graph per cluster.** The loader's run guard refuses a cluster that holds a different run's DatasetSnapshot
  (NeptuneLoading.scala:114-122). So:

| Run | Neptune load? | Class | Notes |
|---|---|---|---|
| A, 10k (window 1) | Yes (A2) | db.r6g.large | fresh cluster; small load, minutes |
| B size 1, 56k fixed (window 2) | No | n/a | A6 measures EMR time, use and cost; the graph equals size 2's |
| B size 2, 56k fixed (window 2) | Yes (A2, the 50k run) | db.r6g.large | fresh cluster (runtime off between windows); about 873 MB of CSV, so about 1 to 1.5 h, unmeasured |
| C, D, E, F (window 2) | use B's loaded graph | db.r6g.large kept | D on db.r6g.large is a different test than L8's t4g.medium note; recorded as a difference |
| Demo (window 3) | use window 2's graph | db.r6g.large | right after window 2, before cleanup (L12) |

- Keeping db.r6g.large through window 2 costs about $0.24 per hour more than t4g.medium. Switching back after the
  load means another plan, a deploy and a writer reboot, and t4g.medium would make D's results worse.
  **Recommendation: keep db.r6g.large for the whole window 2.**
- The loader overrides:
  - each new run is a fresh run ID with a fresh ledger, so a plain `load --manifest M --stores s3,dynamodb,neptune`
    works;
  - `--reload` / `--confirm-no-neptune-job` are only for the Phase 14 run, whose ledger has FAILED attempts (K32);
  - `SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS=10800`.

## 3. The 38 "No Partition Defined for Window" warnings
- **Leave them** (`agent-report-spark-engineer-window-audit.md`).
- They come from 9 global `row_number` windows that run after a top-N cut, at SemanticUnits.scala:211, 361, 457,
  534, 643 and SemanticSummaries.scala:153, 259, 310, 396.
- Each sees at most its configured cap (4000, 500, 500, 4000 or 1000 rows), not graph-sized data. That is consistent
  with run 8's unit counts. They are not a scale risk at 10k or 56k.
- They are recorded as known log noise, and revisited only if `summarySplit` caps grow by orders of magnitude.

## 4. Cost against the $25 total
All estimates. Prices: cost-log.md (Neptune verified), README cost table (EMR from memory, m5.xlarge $0.24 per
node-hour), experiment manifests (LLM per-query assumptions from the Phase 9 report).

**Committed before Phase 15:**
- Phase 14 AWS: about $7.0 so far, plus about $1.4 for tomorrow's db.r6g.large load window, so about **$8.4**.
- Earlier phases: S3 and Secrets Manager pennies, plus API spend in Phases 5, 8 and 9 (not totalled in this log; the
  Phase 9 recordings were under $0.10).
- **The billed total must be read before window 1 (L11).** Planning figure: about **$9 to $9.5 committed.**

**Phase 15:**

| Window | Item | Typical | Worst case |
|---|---|---|---|
| 1 | EMR A, 10k (about 0.6 h, 3 nodes, fixed overhead dominates; NAT) | $0.5 | $1.0 |
| 1 | Runtime about 2 h on db.r6g.large (Neptune $0.66, NAT, Fargate) | $0.8 | $1.2 |
| 1 | Vectors (about 2,000 voyage-4-lite) and a few queries | $0.1 | $0.2 |
| 2 | EMR B size 1: 1 primary + 2 core fixed, about 0.85 h at about $0.77 per hour | $0.65 | $1.2 |
| 2 | EMR B size 2: 1 primary + 4 core fixed, about 0.6 h at about $1.25 per hour | $0.75 | $1.5 |
| 2 | Runtime about 6 h on db.r6g.large (load about 1.5 h, vectors, C, D, E, F): Neptune $2.0, NAT $0.3, Fargate $0.3 | $2.6 | $3.5 |
| 2 | LLM D: 580 requests at most | $1.45 | $4.35 |
| 2 | LLM E: 144 requests | $0.36 | $1.08 |
| 2 | Voyage: the remaining vectors up to the 10,000 total, plus C and F | $0.1 | $0.2 |
| 3 | Demo: about 1 h of runtime plus a few queries | $0.5 | $0.8 |
| | **Phase 15 total** | **about $7.8** | **about $15.0** |

- **Course total:** about $17 typical. The worst case is above $24, so it does not fit if every worst case happens
  together.
- **L11's rule** (billed total plus the window's estimate under $20 before each window): it holds for the typical
  case. Window 2's worst case would break it.
- **Levers, in order:**
  1. Cap D's LLM cost with the manifest's existing per-level request caps (580 requests at most). Watch the ledger
     after level 50 before running level 100; stopping there is a recorded result, not a cut.
  2. Keep window 2 to about 6 h.
  3. EMR is off between pipeline steps.
- These are the controls the human asked for in place of the Wednesday cuts. Each scale and experiment still runs.
  (The specific Wednesday cuts are not recorded in the repository, so this draft cannot list which ones are being
  undone.)

## 5. Schedule to Sat Nov 28
- **Wed Nov 25:**
  - Finish Phase 14: K31 and K32, the db.r6g.large load, embedding, the full smoke test, toggles off.
  - The Phase 14 gate.
  - The human decides D1 to D3.
- **Thu Nov 26:** Phase 15 preparation:
  - dataset-engineer: the 10k cut (and the enriched slices if D2 says so);
  - experiment-engineer: the manifests;
  - infra-engineer: the EMR core-count flag;
  - review, then the human's commits;
  - window 1 (A, 10k), if preparation is done by early afternoon.
- **Fri Nov 27:** window 2 (B on two sizes, the 56k load, C, D, E, F), then window 3 (demo), then archive, cleanup
  and inventories.
- **Sat Nov 28:** the Phase 15 summary and review, Phase 16 write-up, and Phase 17 (fresh-clone build check, final
  review).
- **Mon Nov 30:** the buffer before the 8:00 PM CST deadline.

## 6. Carried from Phase 14 into Phase 15 preparation
- The loader's 30 s StartLoaderJob read timeout isn't configurable. It is fine once S3 is reachable (K29).
- The emulator Terraform root now also creates the Neptune-to-S3 prefix-list rule. Emulator support for it is
  unverified, so Phase 17's fresh-clone check covers it.
- No Phase 14 vectors exist yet; tomorrow's K1 embedding adds 500.
- The other gate carry items are in final-report.md (K17, K18, K21, K22 residuals, and so on).
