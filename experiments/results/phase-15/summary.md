# Phase 15 results summary (L13)

Written by experiment-engineer on 2026-11-28 from the frozen raw results and the collection reports, and repaired once after code-reviewer's review (`docs/agent-runs/phase-15/review-report.md`). Nothing in this file was measured by the writer. Every number comes from a raw file, a run record, a collection report or `docs/agent-runs/phase-15/{decisions,human-approvals,cost-log}.md`, and says which. Region for every run: us-east-1, one account (<account-id>). All times are UTC.

Each experiment has the same parts: **Run record**, **Measured** (facts), **Interpretation** (reading of the facts; hypotheses are labelled HYPOTHESIS), **Failures**. Facts and interpretation are never mixed in one bullet.

## 0. Where the raw files are, and a stated deviation

**Raw files exist after the archive step.** The human runs `scripts/archive-evidence.sh` with the labels `p15-w1` (window 1) and `p15-w2` (window 2). It copies each experiments folder, redacted (`<account-id>`), to `docs/agent-runs/phase-15/evidence/<label>/experiments/<same relative path>`. Until that step runs, the paths below do not exist in the repository, and the raw data exists only under `/tmp/claude-1001/phase-15-*` on the human's machine.

**What the archive does not carry.**
- It copies only plain-text extensions (json, jsonl, txt, log, csv, md, sha256, record, yaml, tsv). It skips `.py` files and every extensionless file (`archive-evidence.sh:174-180`). That includes every `SHA256SUMS`, `07-SHA256SUMS`, `08-SHA256SUMS` and `SHA256SUMS-final`. Those stay in `/tmp` unless the human copies them by hand.
- It rewrites bytes while redacting (`archive-evidence.sh:271-278`). The archived copies therefore cannot be checked against the sums made at collection time.
- Some run folders have no `SHA256SUMS` at all: A, B 2 core, B 4 core, C run 1, C run 2 and F attempt 1 (the runner wrote none). Others hold collection-time sums (D's `load-cN/`, E's `load-MODE/`, F's `metrics/`, some collection folders). So there is no complete integrity record for every raw result.

**Stated deviation for the human to accept.** `prompt.md` L6 and the Evidence list say raw results live in `experiments/results/phase-15/<experiment>/<run-id>/raw/`. This phase does not copy raw files there. The archive is the redaction path (L14), because the raw files hold account-bearing bucket names and S3 URIs. So `experiments/results/phase-15/` holds only this summary, `derived/` and `SHA256SUMS`. Raw files are referenced by their planned evidence paths. The risks of the deviation are the three above: no sums for some folders, sums that cannot be re-checked after redaction, and a single copy under `/tmp` until the archive runs. Accept or reject this deviation at the Phase 15 gate.

**A second disclosure about the raw collection files.** In the collection folders, the redaction placeholder `<account-id>` was spliced into hex IDs and hashes: 75 occurrences in 5 files under `exp-e-retrieval-modes-2rep-extra/` and 44 in 3 files under `exp-a-baseline-extra/` (examples: the entity-resolution jar sha256 in `04-emr-list-steps.json`, and job and query IDs in `02-per-mode-group.json` and `04-spend-E.json`). Those IDs and hashes cannot be re-linked or verified from the archived copy. The runner-written run folders are clean. Raw files are not edited, so this is disclosed here and not repaired.

Planned raw locations (prefix `docs/agent-runs/phase-15/evidence/`):

| Experiment | Run folder (raw, as the runner wrote it) | Collection folder (read-only AWS reads after the run) |
|---|---|---|
| A | `p15-w1/experiments/exp-a-baseline/run-20261126T175609Z-fbe11ac9839e/` | `p15-w1/experiments/exp-a-baseline-extra/`; runtime reads in `p15-w1/experiments/w1-runtime-extra/` |
| B 2 core | `p15-w2/experiments/exp-b-scale-2core/run-20261127T151033Z-69d41a627267/` | `p15-w2/experiments/exp-b-scale-2core-extra/` |
| B 4 core | `p15-w2/experiments/exp-b-scale-4core/run-20261127T162519Z-69d41a627267/` | `p15-w2/experiments/exp-b-scale-4core-extra/` |
| C run 1 (failed) | `p15-w2/experiments/exp-c-embedding-backlog/run-20261127T191454Z-69d41a627267/` | none |
| C run 2 | `p15-w2/experiments/exp-c-embedding-backlog/run-20261127T193336Z-60cd923344d3/` | `p15-w2/experiments/exp-c-embedding-backlog-extra/` |
| D | `p15-w2/experiments/exp-d-query-load/run-20261127T195349Z-60cd923344d3/` | `p15-w2/experiments/exp-d-query-load-extra/` |
| E (2 repeats) | `p15-w2/experiments/exp-e-retrieval-modes-2rep/run-20261127T192158Z-69d41a627267/` | `p15-w2/experiments/exp-e-retrieval-modes-2rep-extra/` |
| F-api attempt 1 (failed) | `p15-w2/experiments/exp-f-api-task-stop/run-20261128T032630Z-60cd923344d3/` | `p15-w2/experiments/exp-f-api-task-stop-extra/` |
| F-api attempt 2 | `p15-w2/experiments/exp-f-api-task-stop/run-20261128T033117Z-60cd923344d3/` | same folder as attempt 1 |
| Window-2 smoke after the Neptune start | none (read-only diagnosis) | `p15-w2/experiments/smoke-after-start-extra/` |

Inside a run folder: `run-record.json`, `runner.log`, `metrics/*`. Collection folders hold numbered files (`01-` and up). Deploy, smoke and package records and `clock-offset-w*.txt` are archived by the same script as records; copies of the clock-offset files are in `exp-a-baseline-extra/07-clock-offset-w1.txt` and `exp-b-scale-2core-extra/07-clock-offset-w2.txt`. The incident record for F-api is `docs/incidents/2026-11-28-f-api-task-stop.md` (INC-2026-11-28-F-API).

## 1. Derived tables and how to reproduce them

All derived tables are in `experiments/results/phase-15/derived/`, written by one script from the raw run folders:

```text
python3 -I experiments/scripts/derive_phase15_tables.py --out experiments/results/phase-15/derived \
  --emr A=<w1>/exp-a-baseline --emr B2=<w2>/exp-b-scale-2core --emr B4=<w2>/exp-b-scale-4core \
  --c C1=<w2>/exp-c-embedding-backlog/run-20261127T191454Z-69d41a627267 \
  --c C2=<w2>/exp-c-embedding-backlog/run-20261127T193336Z-60cd923344d3 --c-extra <w2>/exp-c-embedding-backlog-extra \
  --d <w2>/exp-d-query-load --e <w2>/exp-e-retrieval-modes-2rep \
  --f F1=<w2>/exp-f-api-task-stop/run-20261128T032630Z-60cd923344d3 \
  --f F2=<w2>/exp-f-api-task-stop/run-20261128T033117Z-60cd923344d3
```

`<w1>` and `<w2>` are `/tmp/claude-1001/phase-15-results` and `/tmp/claude-1001/phase-15-w2-results`, or the matching `evidence/p15-w*/experiments` folders after the archive step. The C extra folder needs `02-polls.jsonl` and `05-alarm-history.json`. The script uses the Python 3 standard library; matplotlib is used only for the two PNGs. Offline test: `python3 -I experiments/tests/test_derive_phase15_tables.py` (12 cases, including a mixed `Z` and `-06:00` end-time case and a check that the output scrub works). Numbers marked "(collection report)" came from AWS reads the script does not make (DynamoDB audit rows, CloudWatch, logs); they are cited, not recomputed.

| File | Content |
|---|---|
| `derived/emr-run-summary.csv`, `emr-steps.csv`, `emr-step-ratio.csv` | A, B2, B4: times, nodes, estimated EMR cost; per-step seconds; B2/B4 ratio |
| `derived/c-scale-events.csv`, `c-scale-durations.csv` | C runs: runner events, sample change points, scaling activities, alarm transitions; intervals |
| `derived/d-per-level.csv`, `d-api-service-samples.csv` | D per concurrency level: status counts, latency percentiles, span, rate; api service samples |
| `derived/e-per-mode-group.csv` | E per mode and question group |
| `derived/f-outage-and-jobs.csv` | F attempts as the runner recorded them |
| `derived/tables.md` | All of the above as Markdown |
| `derived/plot-b-steps.png`, `plot-c-timeline.png` | B step times by size; C runner samples |

## 2. Run record common to all runs

- Timestamps (L5). The host clock against the AWS `Date` header: `clock-offset-w1.txt` is 2026-11-26T16:15:45Z against `Date: 16:15:44 GMT`; `clock-offset-w2.txt` is 2026-11-27T14:56:08Z against `Date: 14:56:07 GMT`. The host read 1 s ahead both times, which is the resolution of the header. Timestamps inside AWS CLI JSON are local time (UTC-6) and were converted by the collection agents and by the derive script. In F attempt 2, runner and gateway times differ by 0.4 to 2.8 s with no constant offset, so F uses AWS-side times.
- Commits: A ran at `fbe11ac9839e`. B2, B4, E and C run 1 ran at `69d41a627267`. C run 2, D and F ran at `60cd923344d3` (one deleted line in `queue-scaling.sh`, W2-C1). The window-2 manifests' `approvedCommit` is `ec167a281bf3`; `scripts/run-experiment.sh` accepts it when it is HEAD or an ancestor.
- Dataset manifest sha256 `b7c3d74561a8dd4778cfd4a5b0daef6cf72b6e5321543c8e37db250be921e237`, snapshot `dblp.xml.2026-11-01`, profile `dblp-only` for A, B2 and B4.
- Model and embedding spend is tracked outside the AWS bill (L11 basis (a), decisions.md W2-C2).

## 3. Experiment A: baseline (window 1, 10k works, minimum EMR capacity)

### Run record
- Manifest `experiments/manifests/exp-a-baseline.json`, sha256 `5ff8551ce39dfc0dde857d9c11266c5d3c4ba838755bf3795364959b6a1bf0c8`. Slice `tier-tiny` (10,000 works with the lowest sha256 of the DBLP key, D1).
- Run `run-20261126T175609Z-fbe11ac9839e`, 17:56:09Z to 18:37:52Z, exit 0, COMPLETED. Step Functions `pipeline-fbe11ac9839e-20261126T175641Z`, SUCCEEDED, 17:56:41Z to 18:37:34Z. Pipeline run ID `sc-run:v1:43f85c8e…`; Spark graph run ID `sc-run-v1-29e274d2eb2fff0819f3f893ec64890abbe818a19e7a1aebe18c0ec63f63837e`.
- Limits: EMR min 2, max 2, ECS max tasks 0, concurrency 1, estimate $0.55, ceiling $2.00. Cluster 1 MASTER + 2 CORE `m5.xlarge`, no managed-scaling policy.

### Measured
- Pipeline 2,453 s (40 min 53 s). All 12 EMR steps COMPLETED. EMR step seconds: j01 58.5, j02 2.1, j03 54.2, j04 42.2, j07 44.1, j08 42.1, j05 46.1, j06 36.1, j09 128.1, entity-resolution 26.1, spark 1,200.1, exports 164.1 (`derived/emr-steps.csv`).
- Export report (collection report): `allInvariantsHold` true, all invariant-failure counters 0. 10,000 works, 38,646 researchers, 44,633 mentions, 9,105 institutions, 354 venues. Edges: 251,000 COAUTHORED_WITH, 49,841 AUTHORED, 44,633 RESOLVES_TO, 17,456 AFFILIATED_WITH, 10,000 DERIVED_FROM, 10,000 PUBLISHED_IN. 5,208 mentions not exported (own researcher vertex). Units: paper-abstract 4,000, researcher-profile 4,000, topic-institution-summary 1,000, collaboration-community 500, collaboration-path 50.
- Task counts and shuffle: not recorded by the runner or the collection for A. Hadoop counters were not collected.
- S3: graph run 419 MB in 3,790 objects (export 252 MB, neptune 98 MB).
- CloudWatch (1-minute, 17:55Z to 18:39Z, collection report): ContainerPending max 17.8, ContainerAllocated max 6.2, AppsRunning max 1, YARNMemoryAvailablePercentage 1% to 100%; MemoryTotalMB 24,576; CoreNodesRunning 2. `CoreNodesRequested` has no data (no policy).
- Capacity: 82 samples at 30 s, CORE requested 2 and running 2 in all. No scale event.
- Estimated EMR cost (runner `cost-inputs.json`): 2.05 node-hours at $0.24 = $0.492, pipeline window only. The $0.24 per node-hour is the all-in EC2 plus EMR fee rate (`infra/terraform/README.md:121`); the file says "EC2 plus EMR fee; excludes EBS, NAT".
- Downstream: Neptune load attempt 2 (`--stores neptune`) SUCCEEDED at 19:32:35Z (vertices 19:19:31Z to 19:23:33Z, edges to 19:31:45Z, verify to 19:32:35Z; vertices 2,010,057 records and edges 3,920,243; 0 insert and parse errors; 12/12 counts equal; 200/200 edges). Vectors: 2,000 `paper-abstract` units written (cap `maxUnits=2000`, 2,000 not reached, 0 rejected, 16 Voyage calls, 366,705 tokens, exit 0). Window-1 queries (7 audit rows, 84,995 input and 21,366 output tokens): smoke VERIFIED; retrieval check 3 vector-only (HTTP 200, `SUCCEEDED`, 0 claims, `INSUFFICIENT_EVIDENCE`, 0 ms retrieve) and 3 fused (2 VERIFIED, 1 PARTIALLY_SUPPORTED). Client p50: vector 8.37 s, fused 23.84 s.

### Interpretation
- A is a fixed-size baseline; it has no scale event by design. The spec's scale-out and scale-in events come from C.
- Vector-only abstained because `Runtime.scala:301` skips graph retrieval in vector mode and A's paper units are title-only (the human's reading; read from code, not re-tested).

### Failures and oddities
- Load attempt 1 FAILED at `load#dynamodb#entity-links`: "the EntityLinkCache table holds ER run …, not …. Refused. Changing it is a human action." Expected by plan; Neptune was loaded by a second call. The `load#run` row stays FAILED (`w1-runtime-extra/runledger-run-A.json`).
- The runtime-on deploy record says `DEPLOYED-SMOKE-FAILED`: the expected exit 5 (readyz 503 on empty Neptune before the load). The later smoke passed 6/6.
- Unexplained: the Spark state took 1,452 s against a 1,200 s EMR step, and the next step started about 4 min 13 s after the Spark step ended. B2 had 72 s of overhead there.
- 12 EMR steps ran, not 11 (j02 lasted 2 s). j06 wrote only `_SUCCESS` (no candidates at tier-tiny).

## 4. Experiment B: resource scaling at about 50k works (reported as resource scaling, not automatic elasticity)

### Run record
| | B 2 core | B 4 core |
|---|---|---|
| Manifest sha256 | `24c160a7379b2625b72d2a8292d6e390a67dfe770bf1ddaad8a83c5de9cff15c` | `0085d64ebc99094c5f53fe3b6f1f720d5aede3ff7a4f3f945a27abf6db0882a0` |
| Run ID | `run-20261127T151033Z-69d41a627267` | `run-20261127T162519Z-69d41a627267` |
| Runner window, exit | 15:10:33Z to 16:09:07Z, 0 | 16:25:19Z to 17:00:29Z, 0 |
| Cluster | `emr-7.14.0`, 1 MASTER + 2 CORE `m5.xlarge`, no scaling policy; created 15:05:17Z, ready 15:09:37Z | 1 MASTER + 4 CORE; created 16:19:12Z, ready 16:23:32Z |
| Pipeline run ID | `sc-run:v1:bd9bb52081d1f20a8d128e5c781cf9f5826a0a52fb613394f2d1def17930dd3e` | `sc-run:v1:a09b425db46962e6b8d1b1e09af645aba7e78e735b01e279382b37b3a5500519` |
| Spark graph run ID | `sc-run-v1-de7347186012a2636e641d1f8ad57211d41b26210a37de93d7f32fc1d1f64af3` | `sc-run-v1-2966a78ff0e066035784d40f8b3e44fee6825eb6fa2c44d050e835fe1f4998fe` |
| Limits, estimate, ceiling | EMR min = max = 2, $0.83, $2.00, cap 5,400 s | EMR min = max = 4, $1.12, $3.00, cap 5,400 s |

Slice `tier-small` (56,345 works of 2024), `dblp-only`, commit `69d41a627267`. EMR rejects a pinned policy with min = max (W1-K1), so both are fixed-size clusters with no policy; CORE requested = running in every sample.

**What was held equal, and the `configurationHash` rule (instructor A6).** Equal in the two runs (checked in the two `pipeline-record.json` files, the two `03-emr-describe-cluster.json` files and the two `emr-steps.json` files): the commit, image tag, slice, profile, dataset block, the stage-argument file sha256 and the six artifact sha256 (the jar, wrapper and bootstrap sha256s among them); `ReleaseLabel` emr-7.14.0, `OSReleaseLabel` 2023.12.20261117.0, Hadoop 3.4.2 and Spark 3.5.8; empty `Configurations`; the same `m5.xlarge` instance type and the same 32 GB EBS volumes. The Spark step arguments are the same in form (cluster mode, `--shuffle-partitions 64`, same jar); no executor, memory or dynamic-allocation setting is passed.

**What differs, and why the hash cannot match.** The manifests (`experiments/manifests/exp-b-scale-2core.json:55-57`; `exp-b-scale-4core.json:56`) pre-register that seven fields, `configurationHash` included, must be equal across the two runs, "otherwise the pair is not a comparison and the derived table says so". The `configurationHash` values differ (`f68bad60…` for B2, `216ddc10…` for B4). `configurationHash` is the sha256 of the canonical Step Functions execution input (`scripts/run-bounded-pipeline.sh:420-423`). That input contains: the cluster ID (`:385`), which differs because each run had its own cluster (`j-06567512…` and `j-00209213…`); every filled stage-argument array (`:388-395`), which embed the run segment and run hash (`@RUN_SEG@`, `@RUN_HEX@`, for example `scripts/emr/stage-args/dblp-only/spark.json:21-22`); and, indirectly, the run label (`run_hex` hashes it, `:333`), which differs by design (D4). So the Spark step's `--j09` and `--er` paths differ between the runs (`run=sc-run-v1-bd9bb520…` against `run=sc-run-v1-a09b425d…`), and the hash cannot match across two runs by construction. The core-node count is not part of the hash. **The pre-registered `configurationHash` criterion is therefore not met literally.** It is reported here as not met, with this reason. The manifests were not changed. The derive script does not check the rule; this summary does, in this paragraph, by reading the raw records. The equal fields above are the evidence that the configuration is the same in substance.

### Measured (`derived/emr-run-summary.csv`, `derived/emr-step-ratio.csv`)
| | A (10k, 2 core) | B 2 core | B 4 core | B2 / B4 |
|---|---|---|---|---|
| Pipeline seconds (pipeline record) | 2,453 | 3,467 | 2,069 | 1.68 |
| First EMR step start to last end (s) | 2,409.8 | 3,437.8 | 2,003.4 | 1.72 |
| Sum of the 12 EMR step times (s) | 1,843.8 | 2,967.8 | 1,689.8 | 1.76 |
| Spark EMR step (s) | 1,200.1 | 1,966.2 | 842.1 | 2.33 |
| Other 11 steps summed (s) | 643.7 | 1,001.6 | 847.7 | 1.18 |
| Exports step (s) | 164.1 | 276.1 | 192.1 | 1.44 |
| Node-hours sampled (runner) | 2.05 | 2.90 | 2.917 | |
| Estimated EMR cost, runner (USD; EC2 plus EMR fee at $0.24 per node-hour, excludes EBS and NAT) | 0.492 | 0.696 | 0.700 | |

- Steps B2 then B4 (s): j01 114.5 and 114.6, j02 2.1 and 2.1, j03 68.1 and 52.2, j04 58.2 and 60.1, j07 64.1 and 50.1, j08 64.1 and 64.1, j05 120.1 and 114.1, j06 40.1 and 36.1, j09 138.1 and 106.1, entity-resolution 56.1 and 56.1. Plot: `derived/plot-b-steps.png`.
- Step Functions: B2 SUCCEEDED 15:11:11Z to 16:08:51Z (Spark state 2,038 s); B4 SUCCEEDED 16:25:50Z to 17:00:00Z (Spark state 845 s). Spark step windows: B2 15:29:55Z to 16:02:41Z; B4 16:41:57Z to 16:55:59Z.
- Outputs equal across sizes (B4 collection, item 15): of 73 export-report leaf values, 10 differ (run ID and 9 `timingsMillis`); the five units files have equal line counts, byte counts and entity-ID order, and equal sha256 once the top-level `runId` is dropped. Export counts: 56,345 works, 146,692 researchers, 250,678 mentions, 19,264 institutions, 362 venues; 1,254,930 COAUTHORED_WITH, 281,190 AUTHORED, 250,678 RESOLVES_TO, 43,316 AFFILIATED_WITH; 30,512 mentions not exported; units 9,550; `allInvariantsHold` true in both. S3 sizes differ slightly (graph run 2,004,615,979 bytes in 3,787 objects for B2; 2,005,555,219 in 3,803 for B4); not investigated.
- CloudWatch over each Spark window: `MemoryTotalMB` 24,576 (B2) and 49,152 (B4); `ContainerAllocated` 2.0 (B2) and 4.0 from 16:44Z (B4); `ContainerPending` mean 5.4 and max 26.8 (B2), mean 0.76 and max 2.4 (B4); `YARNMemoryAvailablePercentage` constant 44.27 (B2) and 16.8 to 26 (B4).
- Logs (B4 collection, item 16): each node has 12,288 MB of YARN memory; an executor container is 4 cores and 11,264 MB; the driver container 2,432 MB, so the node with the driver cannot also hold an executor. Executors granted: 1 (4 slots) on B2, 3 (12 slots) on B4. Dynamic allocation asked for more (max desired 213 on B2, 35 on B4); YARN could not place them. Total task time 7,072 s over 76,591 tasks (B2) and 7,185 s over 79,358 tasks (B4); median task 28 ms and 34 ms; p99 787 ms and 798 ms. Job `timingsMillis` B2 over B4: job5-paths 2.48, job4-components 2.99, job8-kcore 2.87, job6-communities 2.28, job11-exports 2.44, job1-canonical 1.57, job2-coauthor-graph 1.87, others about 2.1 to 2.4.
- Spill: B2 logged 8 `UnsafeExternalSorter` disk-spill lines of 576 MiB (15:49:54Z and 15:50:59Z) and 1,222 "Writing block rdd_ to disk" lines on its one executor; B4 logged 0 sort spills and 64 rdd-block disk writes over 3 executors. The "spilling and falling back to sort" lines (2,709 and 2,674) are a 128-entry in-memory threshold, not disk spill. Both runs: no OOM, killed-container, lost-executor, task-failure or failed-stage lines; final status SUCCEEDED.
- Not available: GC pause times, Spark event logs, stage-level skew.
- Downstream of B: only B 4 core was loaded and embedded (W2-2); B 2 core is EMR-only. B4 loader exit 0: `s3#evidence` LOADED (conflicts 0, skipped 1,024, written 0); `dynamodb#artifacts` LOADED (written 1,044); `entity-links` SKIPPED-BY-FLAG; Neptune vertices 8,306,611 and edges 19,796,466; verify 12/12 and 200/200 edges, 0 failures at 18:50:53Z; the Neptune stage took about 62 min (17:48:37Z to 18:50:53Z) against about 30 min planned. Embeds: researcher-profile exit 0 (4,000 written, 0 rejected, 1,544,946 tokens); paper-abstract exit 3 (units 4,000, written 3,000, rejected 391, not reached 609, `unit cap reached: maxUnits=3000`, 559,242 tokens).
- Overlap with A's paper vectors: 391 of B's entity IDs are among A's first 2,000 paper units (rule allowed up to 1,000).
- Pre-E check (corrected form, decisions.md): the 4,000 researcher-profile entity IDs equal run 8's set; all 8 T targets present once with window `all`. The file sha256 differs (B4 `9230af68…`, B2 `630b099f…`, run 8 `616a823a…`) because each unit line carries its run's `runId` (`SemanticUnits.scala:192`).

### Interpretation
- 4 core nodes finished the same input in 0.60 of the pipeline time of 2 core nodes (1.68x) and the Spark step in 0.43 of it (2.33x). The 11 non-Spark steps together changed 1.18x; j01, j02, j04, j08 and entity-resolution are within 2 s.
- The runner's sampled node-hours are about equal (2.90 and 2.917; about $0.70 each), because the cluster has 5 nodes instead of 3 while the pipeline is 1.68x shorter. That holds for these two single runs, for the runner's EC2-plus-EMR-fee estimate over the pipeline window only (it excludes EBS and NAT and the cluster time outside the pipeline).
- HYPOTHESIS H1 (executor slots): the 2.33x Spark speed-up is larger than the 2x node ratio because the driver takes one core node's memory and each executor needs 11,264 of 12,288 MB, so B2 had 1 executor (4 slots) and B4 had 3 (12 slots), 3.0x the compute. Container counts, CloudWatch series and logs support it. The orchestrator's check: 1,966 s minus a fixed part of about 225 s, divided by 3, plus 225 s is about 805 s against 842 s observed. This is an inference from one run per size.
- HYPOTHESIS H2 (fixed serial part): about 200 to 250 s of each Spark step is not task time divided by slots (driver planning, serial stages, S3 commits). Task seconds divided by slots is 1,768 s (B2) and 599 s (B4) against 1,966 s and 842 s of step time.
- HYPOTHESIS H3 (disk spill on B2): the single executor of B2 evicted persisted blocks and spilled sort buffers, which may add time. The logs do not measure its cost.
- Not shown: GC time, per-stage skew, run-to-run variance.
- The manifest's expected 20 to 30 percent assumed a 2x node ratio; the executor ratio here was 3x.
- A to B2 (10k to 56,345 works, 5.63x, both 2 core): pipeline 1.41x, Spark 1.64x, sublinear over two points. HYPOTHESIS: fixed per-step costs dominate the small run (step submission and polling are 10 to 55 s per stage in A's Step Functions times). Not isolated. The comparison is not clean: A ran at a different commit from B, and the two pipeline records show different entity-resolution jar sha256 values (A `ee56874e…ef2da`, B `a20af84a…a88b`). The Spark jar sha256 is the same. So the entity-resolution step change from A to B2 (26.1 s to 56.1 s) mixes input size with a different jar.

### Limits of comparing two sizes (instructor A6)
Two points, one run each, no variance, one instance type. The speed-up depends on the YARN memory layout (H1), so the curve between and beyond the points is unknown. Managed scaling was never exercised, so B shows resource scaling and its effect on time and cost; it does not establish automatic elasticity.

### Failures
Neither B run failed. The first pre-E check (a file sha comparison) was the orchestrator's error and was replaced (decisions.md). The `configurationHash` criterion of the B manifests was not met literally (see the Run record above). Setup failures before B are in section 11.

## 5. Experiment C: embedding backlog, run as the L7 scaling-policy test (window 2)

### Run record
- No deployed service consumes the embedding queue. `worker-service` runs a holding command (`echo 'worker-service: no queue consumer exists, no model call is made'; sleep 1800`; orchestrator-notes.md). C therefore tests the queue-tracking policy: 30 placeholder messages, scale-out to the maximum (2), purge, scale-in. Throughput, retry count, dead-letter count and drain time are not measured: no queue consumer.
- Manifest `exp-c-embedding-backlog.json`, sha256 `39b246c774d4d5b1ddfd68c2b3c4f37a89e5072848053b68e5ac9c182c4cfc90`. Limits: ECS max tasks 2, concurrency 2, estimate $0.65, ceiling $1.00. Queue `scholarchain-course-embedding-work`, service `worker-service`, policy `scholarchain-course-worker-service-queue`.
- Run 1 `run-20261127T191454Z-69d41a627267`, commit `69d41a627267`, 19:14:54Z to 19:14:58Z, RUNNER-FAILED. Run 2 `run-20261127T193336Z-60cd923344d3`, commit `60cd923344d3`, 19:33:36Z to 19:49:29Z (the run record's `endedUtc`), RUNNER-FAILED, exit 1, "purge-failed scale-in-not-by-policy reset-failed".
- Collection folder: 6 read-only polls plus a closing line, 20:02:23Z to 20:14:42Z, none with an error.

### Measured: scale events (`derived/c-scale-events.csv`, `c-scale-durations.csv`)
| UTC | Event | Source |
|---|---|---|
| 19:34:47Z to 19:34:49Z | Seed: 30 sent, 0 failed; SQS Visible 30 from the 19:35 minute | `events.jsonl`; CloudWatch (collection) |
| 19:37:52.304Z | AlarmLow ALARM to OK | alarm history |
| 19:39:13.481Z | AlarmHigh OK to ALARM | alarm history |
| 19:39:13.678Z to 19:39:45.542Z | Scaling activity "desired count to 2", Successful | scaling activities |
| 19:39:19.933Z | ECS started 2 tasks | service events |
| 19:39:21Z | sample desired 2, running 0 | samples |
| 19:39:51Z | sample desired 2, running 2 (event `scale-out-reached` 19:39:52Z) | samples, events |
| 19:42:55Z to 19:43:21Z | runner purge attempt failed (SQS read timeout) | events, `runner.log` |
| 19:43:21Z | event `scale-in-not-observed`, same second as `purge-failed` | events |
| 19:43:42Z to 19:43:59Z | runner reset of the desired count failed (ECS read timeout) | events |
| 19:43:07Z, 19:44:28Z, 19:45:48Z, 19:46:50Z | 4 samples with queue and service null | samples |
| 19:47:24Z | samples good again: visible 30, desired 2, running 2 | collection report |
| 19:48:01Z, 19:49:29Z | `reset-not-confirmed` at 19:48:01Z (`events.jsonl:12` shows the `end` event at 19:48:01Z); the run record ends at 19:49:29Z after two read timeouts in the collect step | events, `run-record.json` |
| 19:50:00Z to 19:51:00Z | the human's manual purge (Visible 30 in the 19:50 minute, 0 from 19:51) | CloudWatch (collection report) |
| 19:53:13.483Z | AlarmHigh ALARM to OK | alarm history |
| 20:07:52.302Z | AlarmLow OK to ALARM (15 x 60 s, below 9) | alarm history |
| 20:07:52.511Z to 20:08:26.412Z | activity "desired count to 1", Successful; task stopped 20:08:03Z; first 1/1 poll 20:09:43Z | activities, polls |
| 20:13:52.485Z to 20:14:27.453Z | activity "desired count to 0", Successful; task stopped 20:13:55.8Z; steady state 20:14:05.9Z | activities, service events |
| 20:14:37Z | first poll with desired 0, running 0, pending 0 | `02-polls.jsonl` |

Derived intervals: seed end to the start of the desired-2 activity 264.7 s (4 min 25 s); seed end to the runner's running-2 event 303.0 s; AlarmHigh ALARM to its activity 0.2 s; AlarmHigh back to OK to AlarmLow ALARM 878.8 s; AlarmLow ALARM to the desired-1 activity 0.2 s; desired-1 activity to desired-0 activity 360.0 s; desired-2 activity to desired-0 activity 2,078.8 s.

Collection report, counted from the first Visible = 0 minute (19:51:00Z), each uncertain by at most 1 minute because the purge fell in the 19:50 to 19:51 window: AlarmHigh to OK 2 m 13 s; AlarmLow to ALARM 16 m 52 s; desired 1 after 16 m 52 s; desired 0 after 22 m 52 s; task stopped after 22 m 55 s; first 0/0 poll after 23 m 37 s. Scale-in came in two steps 6 m 00 s apart.

Other facts: AWS/ECS CPU of the worker service at most 0.043 percent; no Container Insights metrics for it; desired and running between 19:47:56Z and 20:02:23Z are not read directly (no scaling activity in that span). The S3 Vectors count and Voyage ledger before and after C (L7) are not in these sources; the worker has no consumer and makes no model call.

### Interpretation
- The policy scaled the worker service out to its maximum within about 4.5 minutes of the seed and back to 0 by itself, in two steps, after the queue was emptied. This gives the scale-out and scale-in events without a CPU threshold.
- The scale-out and scale-in were seen by read-only polls and CloudWatch after the runner ended. The runner's `scale-in-not-observed` and `scale-in-not-by-policy` are runner outputs (read timeouts), not cloud facts.
- The purge was manual (the human). The runner did not purge, and nobody reset the desired count. The scale-in was the policy's alone.
- HYPOTHESIS (not checked against task stop reasons): the ECS event "started 1 tasks" at 20:10:16Z while desired was 1 fits the holding command's 30-minute lifetime (the 19:39 tasks reached 30 minutes at about 20:09).

### Failures
- Run 1: failed at step 2 of 8, 4 s after start: `lib.sh line 75: queue-and-service-samples.jsonl: cannot overwrite existing file`. Root cause: `queue-scaling.sh:215` created the samples file that `exp_sampler_start` creates again under noclobber. No AWS write; queue 0/0, desired 0, running 0. The folder is kept. Fix: one deleted line (commit `60cd923344d3`) plus `experiments/tests/test-sampler-files.sh`.
- Run 2: read timeouts from the human's WSL to the SQS, ECS and CloudWatch endpoints (about 19:43 to 19:50Z) made the purge and the reset fail. Step 6 (allowed 2,400 s) ended in 0 s: `queue-scaling.sh:277-281` skips the `wait_until scale-in at_zero` when `purge_rc` is not 0; the event is written at `:285`. The human purged by hand at about 19:51Z (disclosed manual intervention, W2-C2). No re-run.
- Unexplained, not diagnosed: the 20:10:16Z "started 1 tasks" event, and the other remaining task (`13562521…`) has no stop event in the service events.
- Dead-letter behaviour was not shown (section 12).

## 6. Experiment D: query load (window 2, levels 1, 10 and 50)

### Run record
- Manifest `exp-d-query-load.json`, sha256 `947ec83f8352d78bfa4b907c0c936f534adb3d809b46eec041f03607a5397a98`. Run `run-20261127T195349Z-60cd923344d3`, commit `60cd923344d3`, 19:53:49Z to 19:57:17Z, COMPLETED, exit 0, "RESULT: PASS 3 levels run". Limits: ECS max tasks 2, max concurrency 50, estimate $1.14, ceiling $3.00.
- Questions `questions-default.txt` (12, retargeted to 2024); `retrievalMode` default (fused); request mode `sync`; request timeout 90 s; stage cap 120 s; request caps 20, 60, 200.
- Levels: c1 19:53:50Z to 19:55:55Z; c10 19:56:14Z to 19:56:41Z; c50 19:57:00Z to 19:57:15Z. The runner clock was about 1 s ahead of the server.
- Not run: `exp-d-query-load-c100` (section 11). D has three levels, one fewer than the spec's "at least four": a stated shortfall.

### Measured (`derived/d-per-level.csv`; latency is client-side curl `time_total_s`)
| Level | Attempted / cap | HTTP counts | 200 answers | 200 latency p50 / p95 / p99 / max (s) | non-200 latency p50 / p95 / max (s) | Span (s) | Attempted per s |
|---|---|---|---|---|---|---|---|
| c1 | 8 / 20 | 200 x 8 | 7 VERIFIED, 1 PARTIALLY_SUPPORTED | 17.43 / 22.85 / 22.95 / 22.97 | none | 125.90 | 0.064 |
| c10 | 60 / 60 | 200 x 3, 202 x 21, 429 x 36 | 3 VERIFIED; 202: 20 QUEUED, 1 RUNNING | 18.86 / 19.87 / 19.96 / 19.98 | 0.33 / 0.74 / 27.34 | 27.35 | 2.194 |
| c50 | 200 / 200 | 202 x 10, 429 x 188, HTTP 000 x 2 | none; 202: 10 QUEUED | none | 1.76 / 7.78 / 12.54 | 14.49 | 13.803 |

- 429 share of attempted: c1 0.0%, c10 60.0% (36 of 60), c50 94.0% (188 of 200). The 27.34 s in the c10 non-200 column is the one 202 RUNNING. 5xx at the gateway: 0 (collection report).
- 429 attribution (collection report): of 224 429s, 204 came from the application (client parsed `OVERLOADED` on 204 rows; app log 204 `POST /v1/query 429`; gateway log 204 x 429, length 190) and 20 from API Gateway throttling (all in c50, 19:57:02Z to 19:57:14Z; empty error code; gateway log 20 x 429, length 31, 1 to 10 ms). The stage's default route throttle is rate 10 req/s, burst 20, no route override; c50 averaged 13.8 req/s and started with 50 simultaneous requests. The client saves no bodies or headers (`load-client.sh:277-282`), so the 31-byte body text (`{"message":"Too Many Requests"}`) is inferred from its length.
- HTTP 000 x 2: curl exit 28, workers 23 and 31, first request of each, 19:57:01Z, `time_total` 10.006 s and 10.002 s, `time_connect` 0.69 s, `time_starttransfer` 0; `--connect-timeout` is 10 s (`load-client.sh:255`).
- c1 stopped at 8 requests: one client sends sync requests one at a time while `date +%s < start + --duration` (120 s; `load-client.sh:250`, `:236`); each took 8.1 to 23.0 s (mean 16.5 s). The cap of 20 never applied. c10 and c50 ended on their request quota (6 and 4 per worker) after 27 s and 15 s.
- Gateway (collection report): Count 60 at 19:56 and 198 at 19:57; 4xx 36 and 188; 5xx 0; gateway latency p95 79 ms at 19:57; integration latency p50 5.7 ms. Client c50 429 latency (median 1.84 s, max 12.5 s) is far above the gateway's 4 to 128 ms.
- Admission (collection report): `QueryService.scala:195-196` capacity = threads + queue as a Semaphore; `:221-222` returns 429 OVERLOADED when `tryAcquire` fails; `scholarchain-defaults.conf:245` sets query threads 4 and queue 16, so 20 jobs fit; task definition `scholarchain-course-api:6` (cpu 512, memory 1024) does not override them. App metrics at 19:56:24Z: executor active 4/4, queue 16/16, jobs QUEUED 16 and RUNNING 4, 429 count 20; breakers CLOSED throughout; no provider signal.
- Jobs: 42 admitted (8 + 24 + 10), all 42 SUCCEEDED with an audit row each. The 31 jobs behind the 202s finished 8.1 to 83.9 s after the client got its 202 (job seconds min 22.5, median 63.4, max 84.9; last update 19:58:29Z): 25 VERIFIED, 4 PARTIALLY_SUPPORTED, 2 abstentions `NO_VALID_PLAN`.
- Scaling and resources: the api service did not scale out (desired = running = 1 on all 14 samples, 19:53:50Z to 19:57:12Z; no ECS event, no autoscaling activity; target min 1, max 2; target tracking on average CPU at 60, cooldowns 60 s and 120 s; AlarmHigh stayed OK). ECS CPU 1-minute average 19:53Z to 19:59Z: 3.6, 9.0, 3.4, 13.3, 16.3, 6.2, 0.5 percent (max 22.15 at 19:57Z); memory about 28 percent (max 28.5). Neptune CPU 1-minute average: 10.5 (19:53Z), 23.7, 37 (19:56Z), 54.1 (19:57Z, peak), 24.6, 26.9, 12.1 (20:00Z). DynamoDB throttle events: none.
- Model spend of D (audit tokens x manifest price $0.10 and $0.50 per M tokens, `claude-haiku-5-5`, Voyage excluded; estimated): c1 $0.0228 (8 rows), c10 $0.0652 (24), c50 $0.0280 (10), total $0.1159 for 42 rows (646,965 in, 102,439 out); 16.6% of the manifest's typical $0.70 because only 42 of 280 requests were admitted. Voyage 42 calls, about $0.0008.
- Not summarized per level: vector-query latency and LLM latency. They exist per job in the audit rows (LLM 7 to 21 s per job).

### Interpretation
- D measured admission control, not throughput. c10 and c50 ended on their request quotas inside 27 s and 15 s, so neither held load long enough for the CPU policy (3 x 60 s above 60 percent); c1 was bounded by the 120 s stage. The deployed bound is 20 concurrent jobs, then 429.
- 429 OVERLOADED is a result, not a failure to hide (L8). There was no 503.
- The client latency of c50's 429s includes load on the client host or network; it is not service latency.
- HYPOTHESIS: the bottleneck was the 20-job admission limit and the LLM time per job, not CPU (CPU max 22.15 percent supports it; not tested with a larger task).
- HYPOTHESIS: the two HTTP 000s are TLS handshakes that did not finish in 10 s under 50 simultaneous new connections. Not tested.
- The api never scaled out, so C is the source of the scale events (L8).

### Failures
No level failed as a run. Results not to be read as success: 224 of the 260 requests at c10 and c50 got 429 (36 + 188) and 2 got no HTTP status. c100 was not run.

## 7. Experiment E: retrieval modes (window 2, 2-repeat variant)

### Run record
- Manifest `exp-e-retrieval-modes-2rep.json`, sha256 `ede5b4749133aae312fadd392698ce44d61e97a9d47e6df4f1c3ef677c3144e7`. Run `run-20261127T192158Z-69d41a627267`, commit `69d41a627267`, 19:21:58Z to 19:32:31Z, COMPLETED, exit 0, "RESULT: PASS". Limits: concurrency 2, request timeout 90 s, cap 3,600 s, estimate $0.68, ceiling $2.00.
- Questions `load-tests/questions-e.txt`, 16 questions in two groups kept apart: G (`question_index` 0 to 7, graph questions) and T (8 to 15, topic questions about 8 researchers from run 8's profiles). 2 repeats per mode, 32 requests per mode, 96 in total, each with a distinct idempotency key.
- Windows: fused 19:21:59Z to 19:26:24Z; graph 19:26:25Z to 19:29:36Z; vector 19:29:37Z to 19:32:31Z.
- The 4-repeat variant was not run (section 11); the two are never pooled. OpenSearch is not implemented, so there is no fourth mode.

### Measured (`derived/e-per-mode-group.csv`; client latency, 200 responses; n = 16 per mode and group)
| Mode | Group | HTTP | Client status | p50 / p95 / max (s) | Mean claims per 200 |
|---|---|---|---|---|---|
| graph | G | 200 x 16 | VERIFIED x 16 | 16.11 / 22.02 / 22.81 | 8.38 |
| graph | T | 200 x 16 | VERIFIED x 16 | 7.97 / 9.47 / 9.78 | 1.12 |
| fused | G | 200 x 15, 202 x 1 | VERIFIED x 15; the 202 is RUNNING | 20.76 / 26.33 / 27.05 | 8.60 |
| fused | T | 200 x 16 | PARTIALLY_SUPPORTED x 14, VERIFIED x 2 | 14.65 / 16.80 / 18.16 | 2.75 |
| vector | G | 200 x 16 | PARTIALLY_SUPPORTED x 4; 12 abstentions (`SUCCEEDED`, 0 claims, `INSUFFICIENT_EVIDENCE`) | 8.61 / 12.49 / 14.18 | 0.44 |
| vector | T | 200 x 16 | PARTIALLY_SUPPORTED x 15; 1 abstention (`SUCCEEDED`, 1 claim, `INSUFFICIENT_EVIDENCE`) | 13.13 / 15.17 / 16.04 | 2.06 |

- Per mode: graph 32 of 32 HTTP 200, all VERIFIED; fused 31 HTTP 200 (17 VERIFIED, 14 PARTIALLY_SUPPORTED) and 1 HTTP 202; vector 32 HTTP 200 (19 PARTIALLY_SUPPORTED, 13 abstentions).
- Abstentions (all kept): 13, all in vector mode (12 on G, 1 on T). The client labels an abstention `SUCCEEDED`; the 12 on G have 0 claims, and the one on T has 1 claim (`load-vector/requests-w1.tsv:8`). The audit row has `answerStatus` null and an abstention reason. Under the manifest's rule they count as failed quality. Adachi questions 2 and 3 in vector mode abstained or stated that no graph or metric evidence exists; graph and fused answered them VERIFIED.
- Provider limits: 0 requests with a provider signal in all three modes; no 400, 429 or 503; `stopped` false.
- Entities: the named G researchers (Radu Timofte, Masaki Adachi) resolved in every request; all 48 T requests resolved their researcher.
- The 202 (collection report): fused, `question_index` 7 ("What collaboration communities are around Radu Timofte in 2024?"), repeat 0, started 19:22:50.499Z, 202 RUNNING after 27.11 s (the 25 s sync wait). The job ended SUCCEEDED, VERIFIED, created 19:22:50.026Z, updated 19:23:16.335Z (26.3 s), about 1.3 s before the client received the 202. It counts as not completed in E (client: 202, 0 claims). Its audit row exists (15,189 in, 4,106 out tokens).
- Spend of E (audit tokens x manifest price, `claude-haiku-5-5` in all 96 rows; estimated): graph $0.057719 (322,752 in, 50,888 out), vector $0.059407 (414,768 in, 35,860 out), fused $0.085519 (475,276 in, 75,982 out), total $0.202645, mean $0.002111 per query, 0.826 of the manifest's LLM estimate $0.2453. Voyage query embeddings (64 calls, 676 tokens) not priced. The 96 client requests link one-to-one to 96 audit rows by idempotency key (0 link problems).
- The B paper embed's rejected-vectors report: 391 lines, 391 unique keys, all `key reused with different text`, all `paper-abstract`. The existing vectors for those keys keep A's `runId` and A's text.

### Interpretation
- On this one question set, graph answered all 32 requests VERIFIED; fused gave 17 VERIFIED, 14 PARTIALLY_SUPPORTED and one request left RUNNING; vector never gave VERIFIED. G and T differ strongly in every mode, so the table keeps them apart.
- Vector-only abstains on collaboration questions because graph facts are needed to verify them (the human's reading; `Runtime.scala:301` skips graph retrieval in vector mode). Phase 16 measures retrieval quality offline; E supplies the raw requests, verdicts and answers.
- With the default `restrictSemanticToRun = true`, an A-era paper vector is not retrieved by a B-served query (rag-engineer, decisions.md), so the 391 A-text vectors do not feed E's answers. Read from code and configuration, not tested live here.
- The client TSVs keep status, claims, error code and latency; retrieved items and final answers are in the QuerySession and audit tables and the collection files.

### Failures
No run failed. The 202 and the 13 abstentions are results. The 4-repeat variant was not run.

## 8. Experiment F: failure and recovery (F-api: stop one api task)

F-api is Experiment F of record (L10). `exp-f-failure-recovery` (the worker variant) never ran (section 11). The incident record is `docs/incidents/2026-11-28-f-api-task-stop.md` (INC-2026-11-28-F-API, written by incident-responder); this section summarises the experiment and cites that record for the diagnosis. The service-engineer's read-only diagnosis is `docs/agent-runs/phase-15/agent-report-service-engineer-f-api-stop-look.md`.

### Run record
- Manifest `exp-f-api-task-stop.json`, sha256 prefix `68b6b2da6091`, commit `60cd923344d3`, approvedCommit `ec167a281bf3`, ECS max tasks 2, concurrency 3, estimate $0.30, ceiling $1.50, cap 1,800 s.
- Attempt 1 `run-20261128T032630Z-60cd923344d3`, 03:26:30Z to 03:30:24Z, RUNNER-FAILED (run record exit 1; the human recorded exit 4, FAIL).
- Attempt 2 `run-20261128T033117Z-60cd923344d3`, 03:31:17Z to 03:40:31Z, COMPLETED, exit 0, PASS.
- Load: async, 2 clients every 8 s for 240 s, up to 60 requests, `questions-default.txt`, an idempotency key per request; readiness every 5 s; job polls every 20 s; replays of every request afterwards.

### Measured: attempt 2 timeline (AWS-side times, collection report; `derived/f-outage-and-jobs.csv` for the runner's samples)
| UTC | Event |
|---|---|
| 03:33:33.239 | Last good gateway response before the stop |
| 03:33:36.287 | Stop issued (ECS `stoppingAt`, `stopCode` UserInitiated; the human's marker says 03:33:38Z on the WSL clock) |
| 03:33:38.044 | First gateway 500 |
| 03:33:41.045 | Replacement task created; "started 1 tasks" at 03:33:41.091 |
| 03:33:46.809 | Old app still serves `/healthz` 200 (service-engineer report) |
| 03:33:48.741 | Last app log line of the old task: `Exception in thread "sc-query-2"` (truncated; not linked to a job) |
| 03:33:59.780 | Old task `executionStoppedAt` (stoppedAt 03:34:26.613, exit 143) |
| 03:34:07.260 | The only gateway 503 |
| 03:34:09.011 / 03:34:11.892 | New app "listening on 0.0.0.0:8080" / "ready" |
| 03:34:12.077 | First successful gateway request (readyz 200) |
| 03:34:13.066 | Replacement `startedAt` |
| 03:34:49.964 | Service steady state |

- Outage: first gateway 500 to first 200 = 34.0 s; STOPPING to first app readyz 200 = 36.2 s; STOPPING to replacement `startedAt` = 36.8 s. Runner samples (derived): last 200 at 03:33:34.534Z, first non-200 at 03:33:39.808Z, first 200 at 03:34:14.920Z: 35.1 s from the first non-200, 36.9 s from the human's marker, 40.4 s as an upper bound from the last good sample; readiness codes in the outage 500 x 6 and 503 x 1; second consecutive 200 at 03:34:17.644Z.
- Layers: all 14 gateway 500s (03:33:38.044Z to 03:34:02.422Z) came from API Gateway ("No target endpoints found for integration", Cloud Map; 23 to 58 ms; 35-byte body); the app log has no 500 in the window. The 503 was also API Gateway (38 ms, 33-byte body). Body texts are inferred from lengths.
- Requests (derived): 52 async requests got 202 and a job; 8 got 500 and no job.
- Jobs (QuerySession, collection report): 120 tracked jobs, all found. Of 4 jobs in flight at the stop, 3 finished SUCCEEDED during the old task's shutdown window (updated 03:33:37.5, 03:33:41.9, 03:33:44.8); 1 (`75e8b9da…`, created 03:33:31.798Z, last update 03:33:46.285Z, stage synthesis) stays RUNNING in the table. A read shows it FAILED `JOB_ABANDONED`, derived at read time by the staleness rule (`docs/api.md:141`, 300,000 ms, from 03:38:46.285Z). It has no audit row, so its tokens were not recorded.
- Idempotent replay (derived, 03:40:03Z to 03:40:25Z): the 52 requests that had a job replayed to the same job (`Idempotent-Replayed` true): 51 HTTP 200 SUCCEEDED and 1 HTTP 202 FAILED (the abandoned job). The 8 requests that got 500 had no job; their replays created 8 new jobs (202 QUEUED), all later SUCCEEDED and VERIFIED. A replay returns the stored job, including a FAILED one, and does not re-run it (Phase 10 G3, reported as observed).
- Abstentions (collection report): 7 of the 119 jobs with a bundle, none caused by the stop. Attempt 1: two `INSUFFICIENT_EVIDENCE` "graph read … did not finish within 10000 ms" (retrieve 10,001 and 10,002 ms, created 03:26:40Z), one `INSUFFICIENT_EVIDENCE` "no claim could be verified", two `NO_VALID_PLAN`. Attempt 2: two `NO_VALID_PLAN`, before the stop.
- Resources (AWS/ECS, 60 s): api CPU 4 to 12 percent average before the stop; 03:34Z average 50.1 and max 95.0 percent (replacement start-up); 03:35Z 35.6 and 54.7; 03:36Z to 03:39Z 0.7 to 0.9; 03:40Z 16.2 and 33.9 (replays). Memory 28.4 to 29.1 percent before the stop. Task 0.5 vCPU, 1 GiB.
- Model spend (audit tokens x manifest price; estimated): attempt 1 $0.163607 (60 bundles, 915,707 in, 144,072 out); attempt 2 $0.161773 (59 bundles, 924,045 in, 138,737 out); total $0.325380 against the manifest's $0.30. Voyage 1,595 tokens, about $0.00029. The lost job's calls are unrecorded (HYPOTHESIS: about $0.0027). Replays of existing jobs made no model call.
- Retry, dead-letter, idempotency, recovery: recovery (replacement started, readiness back in about 34 to 37 s) and idempotency (same job on replay) were shown. Retry was shown only as client-side idempotent replay. Dead-letter was not shown (section 12).

### Interpretation
- Of the accepted jobs, 3 of 4 in-flight jobs finished, 1 was abandoned and reads as FAILED, and the 8 refused requests were replayed into new jobs that succeeded. The abandoned job stays RUNNING in the table; only the read-time staleness rule shows FAILED. The read-time rule is designed and documented (`docs/api.md:141`, `README.md:98`, `docs/runbook.md:229`).
- **Shutdown defect (a Phase 17 known limit; verdict "partly designed, partly a defect", INC-2026-11-28-F-API section 7).** The SIGTERM path is neither designed nor documented. The shutdown hook (`ServiceMain.scala:148-151`) calls `ApiServer.stop` (`HttpLayer.scala:400-404`): `server.stop(0)`, then `app.shutdown()` (`ServiceApp.scala:262-265`), then `front.shutdownNow()`. `Bulkhead.stop` is `pool.shutdownNow()` (`HttpLayer.scala:284`), which interrupts every worker and drops queued tasks. There is no readiness flip, no stop to new work and no `awaitTermination` in `modules/services/src/main` or `modules/rag/src/main`. `runJob` catches only `NonFatal`, which excludes `InterruptedException` (`QueryService.scala:508-510`), so an interrupted job skips `persistFinal`, `metrics.jobFinished`, `permits.release()` and `done.complete` (`:511-514`). Its row stays RUNNING, and its audit row and token spend are lost. ECS sets no `stopTimeout` in Terraform, so its 30 s default applies. The human decided no code change before submission (decision W2-X); the owner of a later fix is service-engineer, with the test described in the incident record. This is stated from code and the incident record, not re-tested here.
- HYPOTHESIS (SIGTERM delay): SIGTERM reached the JVM late, about 10 to 12 s after ECS STOPPING, between 03:33:46.8 and 03:33:48.7. Basis: `/healthz` was served at 03:33:46.809, so `server.stop(0)` had not run by then. The delay is unexplained and the SIGTERM time is recorded nowhere. If it holds, the 3 jobs that finished completed under normal operation, not through a graceful drain, and nothing in the code decides which jobs survive.
- HYPOTHESIS: the old task's `Exception in thread "sc-query-2"` killed the abandoned job. The line is truncated (the JDK default handler's first print; the rest of the trace is lost, possibly because the log pipe closed during the stop, unproved) and the thread was not linked to the job. The best guess for the class is `java.lang.InterruptedException` from `shutdownNow`. The api log group expires that line after 14 days (about 2026-12-11).
- Use the AWS-side times for outage length; the runner and gateway clocks differ by 0.4 to 2.8 s with no constant offset (WSL clock behaviour is a hypothesis).

### Failures (all kept)
- Attempt 1: nothing was stopped. The "HUMAN ACTION: stop ONE api task now" block went only to `runner.log`: `experiments/runners/api-task-stop.sh:265-277` writes it to stdout and `scripts/run-experiment.sh:180-187` sends all runner output to the log. The 150 s gate timed out ("no stop signalled"). No api task stopped between 03:26:30Z and 03:31:17Z (ECS events and describe-tasks). All 60 requests got 202, all 60 jobs SUCCEEDED. The two 10 s graph-timeout abstentions at 03:26:40Z are in attempt 1's window.
- Attempt 2: PASS, but its job observation is not valid. All 670 job polls (174 in attempt 1) returned HTTP 403 with no state. The path `GET /v1/jobs/sc-job:v1:…` has colons and is signed by curl 7.81 `--aws-sigv4` (`load-tests/async-probe.sh:236`, `:353`). API Gateway rejected it before the integration (all 844 gateway 403s: length 23, no integration error, 0 to 3 ms; 174 + 670 = 844). Colon-free paths with the same signer worked. HYPOTHESIS (the signing cause): colon paths signed by curl `--aws-sigv4` are signed wrongly. It is established by elimination, strongly supported, not reproduced with a correct signer, and alternatives are not excluded; it looks like the failure of decision K34 (`scripts/smoke-test.sh:14-16`, `:54-58`). Consequences:
  - The runner's "36 non-terminal at the stop" (`api-task-stop.sh:313-319`, written `:321-322`) counts jobs submitted before the stop. The true in-flight count from QuerySession is 4.
  - The runner's "0 abandoned" (`:375`, written `:377`) is not a measurement of zero: nothing was observed. The true count is 1.
  - Polling ran the full 360 s (`abandon_wait=360`, `:77`; loop `:366-371`) because a 403 counts as pending (`async-probe.sh:356-358`).
  - `JOB_ABANDONED` was not captured in any recorded response.
- 14 gateway 500s and 1 gateway 503 in the outage; 8 load requests lost to 500 and replayed.

## 9. Vectors (instructor A5, prompt L4)

| Index | Source | Count | Run |
|---|---|---|---|
| `collaboration-community-v1` | Phase 14 run 8 | 500 | `sc-run:v1:9177977c…` |
| `paper-abstract-v1` | A | 2,000 written | A's graph run |
| `researcher-profile-v1` | B 4 core | 4,000 written | B's graph run |
| `paper-abstract-v1` | B 4 core | 3,000 written, 391 rejected, 609 not reached | B's graph run |
| Total after B | | 9,500 (paper-abstract 5,000, researcher-profile 4,000, collaboration-community 500) | |

- 9,500 is within the 10,000 limit. The 391 rejected units were not written; their keys held A's vectors. Window-2 retrieval is restricted to B's run (`restrictSemanticToRun = true`).
- Embedding tokens (embed records as reported by the human): A 366,705; B researcher-profile 1,544,946; B paper-abstract 559,242; total 2,470,893. At the $0.18 per million tokens price cited in the F-api collection, about $0.44 before any free tier. The price basis and free tier are not confirmed (cost-log.md). Estimated; the Voyage invoice is the source at Phase 16.
- Retrieval check: A: vector 3 of 3 HTTP 200 (all abstentions) and fused 3 of 3; B: E's vector and fused modes.
- The exit-3 paper embed: the cap alone gives exit 0 (`EmbeddingQueue.scala:117-125`, `:199-205`, per the orchestrator); the 391 rejects make the run not-ok, so exit 3. Expected by the B overlap rule; 3,000 + 391 + 609 = 4,000.
- Paper-abstract units in the `dblp-only` profile have no abstract field (title and metadata).

## 10. Costs (all estimated; billed amounts come at the Phase 16 gate, L11)

| Item | Manifest estimate | Ceiling | Source | Actual or recomputed (estimated) |
|---|---|---|---|---|
| A | $0.55 | $2.00 | runner `cost-inputs.json` (EC2 plus EMR fee at $0.24 per node-hour, pipeline window; excludes EBS, NAT) | $0.492 (2.05 node-hours) |
| B 2 core | $0.83 | $2.00 | same | $0.696 (2.90 node-hours) |
| B 4 core | $1.12 | $3.00 | same | $0.700 (2.917 node-hours) |
| C | $0.65 | $1.00 | no model call; runtime hours | not itemised |
| D | $1.14 | $3.00 | audit tokens x manifest price | model $0.1159 |
| E 2-repeat | $0.68 | $2.00 | same | model $0.2026 |
| F-api | $0.30 | $1.50 | same | model $0.3254 (both attempts) |

- Window 1 (cost-log.md, orchestrator estimate): about $1.8 pre-tax, about $2.1 with tax: A's cluster about $0.80, the failed first cluster about $0.43, NAT about $0.18, Neptune about $0.35, Fargate, API Gateway, CloudWatch and S3 about $0.05; model about $0.02. The human's posted Cost Explorer usage for Nov 26 was $1.98 pre-tax (cost-log.md).
- Window 2 (cost-log.md, from timestamps, pre-tax): B-2core cluster about $0.86 (manifest 0.83); B-4core cluster about $1.44 (manifest 1.12, includes the collection and runtime-plan wait); runtime (Neptune `db.r6g.large` $0.3287 per hour, NAT, Fargate: about $0.43 per hour) from 17:26Z; Neptune stopped 19:59Z to 03:20Z (a planned 3 h break ran about 7.3 h, about +$0.3 to $0.45 with tax); the toggles-off apply ended 04:45:04Z and nothing bills by the hour afterwards. Runtime after the break (about 03:10Z to 04:45Z) about 1.6 h, about $0.68.
- **EMR cluster time was not limited to the pipeline.** The runner's EMR costs above cover only the pipeline window. The clusters ran longer (cost-log.md:23-27, :58): A's cluster ran to about 18:55Z, after its pipeline ended at 18:37:34Z; B 4 core's cluster ran to about 17:28Z, after its pipeline ended at 17:00:19Z (it includes the collection and runtime-plan wait); and the failed window-1 cluster billed idle from about 16:28Z (section 11). The cost-log figures for the clusters ($0.80, $0.86, $1.44) are the better estimates of EMR spend. They are also estimates.
- **A10: OPEN, a human decision at the gate (instructor A10: "$25 ceiling unchanged: AWS before credits plus all API costs", `docs/agent-runs/instructor-approval-2026-11-19.md:25, :46`).** Two figures, on two different bases:
  - **L11 basis (a)** (the human's measure for the project: the bill minus the Nov 21-22 accident, with tax, model and Voyage excluded): posted usage $11.53 pre-tax ($13.26 with tax, Nov 23 to 26). The orchestrator's projection after window 2 is about $19.4 to $19.95 with tax, under $20 on the estimate, no margin left; confirm with Cost Explorer once Nov 27 and 28 post (cost-log.md). This basis excludes the accident of Nov 21-22 ($27.86 pre-tax, about $32.0 with tax; `cost-log.md:8`). No record shows the instructor accepting that exclusion.
  - **The instructor's wording** (AWS before credits plus all API costs, with no exclusion): the whole-month bill was already $40.35 including $5.24 tax before window 1 (`cost-log.md:7`), which is above $25 before windows 1 and 2 are added. Whether the accident counts toward the ceiling is not for this summary to decide.
  - Known unknowns on both bases: Voyage spend (about $0.44 of embedding tokens, estimated above, price basis not confirmed; plus earlier phases' and the demo's calls); Anthropic spend of earlier phases (the human's console; not in these sources); the Anthropic balance of window 2 (about $0.67, below) is audit tokens, not billed dollars; credits (billed amounts before and after credits are not in this file). The orchestrator's own A10 line counts basis (a) plus these and gets about $20.5 to $21.5 with tax (`cost-log.md:120-124`); that also excludes the accident.
  - So A10 is stated as open. The writer does not mark it met.
- Model spend, tracked separately (Anthropic prepaid balance): window 1 about $0.02; window 2: E $0.2026, D $0.1159, F-api $0.3254, one smoke $0.0039; about $0.67 plus a few cents for smokes, the demo and block C. Audit tokens are not billed dollars; the console balance is the cross-check. Tokens of the lost F-api job and of audit rows that expired before a scan are not counted.
- No T4g surcharge: window 2 kept `db.r6g.large` (a recorded difference from L8).
- Billed amounts before and after credits: not in the sources of this summary.

## 11. Not run, cut, superseded, and setup failures

Not run, with the reason:
- `exp-d-query-load-c100`: cut by the order applied up front (runbook-window2.md W2-4) to keep the window under the L11 limit. D has levels 1, 10 and 50.
- `exp-f-failure-recovery` (worker stop): cut by the same order. F-api (L10) is Experiment F of record; the worker variant could not have shown dead-letter either (its manifest says so).
- 4-repeat E (`exp-e-retrieval-modes.json`): E-2rep chosen on the day because window 2 tracked over its estimate (cost-log.md). Never pooled.
- `exp-b-burst.json`: never run; superseded by the two B manifests (D3); removed with `git rm`.
- A and B were not repeated.

Setup failures before or between runs (none is an experiment run):
- Window 1, plan 1: `PutManagedScalingPolicy` returned 400 "The specified max capacity must be greater than min capacity" (W1-K1). The cluster from that apply billed idle from about 16:28Z, and the refused `p15-w1-toggles-off-1` deploy (exit 2, dirty tree, W1-P) left it idle (about $0.6 with the NAT, cost-log.md). The fix made fixed-size clusters with no policy.
- `aws emr list-instance-groups` is not an operation of the installed CLI (2.39.3), so the runner's instance-group samples had been silently null before the W1-K1 fix.
- Window 2, smoke after the Neptune start (03:21:34Z): check 3 failed (HTTP 200 with an abstention, request `43089b4a…`). Diagnosis (incident-responder): the first graph read (researcher-name lookup) took 10,011 ms against the 10,000 ms timeout; the runtime abstained `INSUFFICIENT_EVIDENCE` with 0 claims, by design (no retry, no breaker trip). The engine had restarted about 80 to 90 s before (`EngineUptime` 85 s). Of 179 stored bundles with a resolve latency, this is the only one at or above 9 s (median 2,593 ms, p99 6,014 ms). The rerun 2 min 20 s later passed 6/6. Cold start is a HYPOTHESIS (probable; mechanism not confirmed). Two other queries abstained on a 10 s retrieve timeout at 03:26:40Z, under load, so timeouts also occur outside a cold cache. Neptune events show four "Recovery of the DB instance has started" events from 03:10Z and a second 8 s restart at 03:20:07Z; unexplained. The runtime-on deploy record also says `DEPLOYED-SMOKE-FAILED`.
- B4's first pre-E criterion (a file sha) was replaced (section 4).

## 12. Limitations

- Two EMR sizes only, one run each, one instance type, no repeats. Resource scaling, not automatic elasticity. EMR managed scaling was never exercised (EMR rejects a pinned policy). The B manifests' literal `configurationHash` rule was not met, and cannot be met by construction (section 4).
- Scaled-down data (instructor approval): about 10k works (A) and 56,345 works (B), not 100k. Each run exports 4,000 paper-abstract and 4,000 researcher-profile units; at most 9,500 vectors in total. The AWS runs are `dblp-only`.
- C is a scaling-policy test because no deployed service consumes the embedding queue (L7). Throughput, drain time, retry count and dead-letter count were not measured.
- Dead-letter behaviour was not shown. The redrive policies exist in Terraform (`modules/messaging`, `max_receive_count` 5), but no consumer reads the queues, so no message can reach a dead-letter queue (decisions.md W2-X). F-api shows recovery and idempotency, and retry only as client-side idempotent replay.
- D has three levels (c100 not run), measured admission control and not throughput, held each level 15 to 126 s, and the api never scaled out. API Gateway's default route throttle (rate 10 per second, burst 20) shaped c50; where it is set is not established in these sources. Latency is client-side. LLM and vector-query latency are not summarized per level.
- E used 16 questions (8 G, 8 T), 2 repeats, one run per mode, sequential in one 10-minute period; the 202 and the abstentions are results, not retried. It measures status, claims and latency, not recall or groundedness (Phase 16, offline). OpenSearch is not implemented.
- L7 and L9 outcomes: L7 no consumer, C is a scaling-policy test; L9 `retrievalMode` is deployed and E ran live.
- Single Region (us-east-1) and a single account; one deployment per window. The load client ran from one WSL host, so client latencies include that host and network.
- Metrics: no Spark event logs, no GC data; no Hadoop counters for A and B beyond CloudWatch and logs; task counts exist only for B's Spark job (from logs); no per-step `describe-step` files (`list-steps` holds each step's times).
- Costs are estimates: runner estimates, audit tokens x manifest prices, and timestamp arithmetic. Billed amounts, before and after credits, come at Phase 16. Audit rows may have expired before a scan (rows before 19:12Z on Nov 27 were not returned in E's scan). A10 is open (section 10).
- **Phase 17 known limit: the api shutdown path** (section 8; INC-2026-11-28-F-API section 7 and 11). The shutdown hook has no drain, readiness flip or bounded wait, and an interrupted job gets no terminal write (`ServiceMain.scala:148-151`, `HttpLayer.scala:400-404` and `:284`, `ServiceApp.scala:262-265`, `QueryService.scala:508-514`). No test or doc covers it, and `README.md` "Known limits" (`:250`) has no entry. The human decided not to change code before submission (decision W2-X); the fix owner is service-engineer, and documentation-engineer adds the entry in Phase 17.
- Known runner limits (decisions.md W2-X; recorded as known limits, no code change before submission):
  - `experiments/runners/api-task-stop.sh:265-277` with `scripts/run-experiment.sh:180-187`: the human-action gate block reaches only `runner.log`.
  - `load-tests/async-probe.sh:236` and `:353`: colon paths signed with curl `--aws-sigv4` got HTTP 403 (the signing cause is a HYPOTHESIS by elimination, not reproduced; see section 8); `:356-358`: a poll with no state counts as pending, so the failure is silent.
  - `experiments/runners/queue-scaling.sh:108-124` (`sample_scaling`: one-attempt reads with `2>/dev/null` turn a failed read into null, no retry), `:124` (`last_field` turns null into "x", which `at_zero` at `:156-161` does not count as 0), `:163-173` and `:177-190` (`purge_queue`, `reset_desired`: one attempt each; a failed describe gives "unknown"), `:277-285` (a failed purge skips the scale-in wait).
  - `api-task-stop.sh:313-322`, `:375-377`, `:77`: the runner's "non-terminal at the stop" and "abandoned observed" figures come from polls that were all 403.
  - `load-tests/load-client.sh:277-282`: only parsed fields are saved, no bodies or headers; `:255` connect timeout 10 s; `:250`, `:236` the duration loop that ended c1 at 8 requests.
- C's scale-out and scale-in were seen by read-only polls after the runner ended; the runner's `scale-in-not-observed` is not a cloud fact. Scale-in times carry up to 1 minute of uncertainty from the manual purge.
- HYPOTHESES (not established): B's executor-slot speed-up (H1), serial part (H2), disk spill (H3); the cold-start cause of the first window-2 smoke failure; the colon-signing cause of the 403s (by elimination, not reproduced); the TLS reading of the two HTTP 000s; the 30-minute task lifetime reading in C; the SIGTERM delay of about 10 to 12 s; the link between the old task's exception and the lost job, and the exception's class.
- Not covered here: the 102k local run, fixture tests, and the entity-resolution gold-set evaluation (A7, A8).
- The writer made no AWS call and read only frozen local copies. Where a number cites a collection report, the raw file behind it is in the matching collection folder, except for IDs that the redaction spliced (section 0).

## 13. The instructor's conditions A1 to A11 (`docs/agent-runs/instructor-approval-2026-11-19.md`)

Status words: met, not met, open, stated, not applicable to Phase 15 experiments.

| # | Condition | Status | Evidence |
|---|---|---|---|
| A1 | A small real-DBLP run first, end to end on AWS | Stated, outside this phase | Prompt L3 puts it in Phase 14 (AP7, Phase 14 run 8). Run 8 is `ap7-tier-small-8`: tier-small, 56,345 works and 250,678 mentions (`phase-14/final-report.md:27, :34`), the same slice as B and larger than A (10,000 works). Not re-run here; not re-verified by this writer. |
| A2 | 10k and 50k runs each use EMR, Spark, Neptune, DynamoDB, S3 Vectors and the HTTP service | Met for A and for B 4 core; B 2 core is EMR-only by decision | A: EMR (section 3), Neptune load attempt 2 SUCCEEDED, `dynamodb#artifacts` loaded, `entity-links` refused (Neptune-only re-run), 2,000 vectors, HTTP queries. B 4 core: EMR, `s3#evidence`, `dynamodb#artifacts`, Neptune, 7,000 vectors written, E and D through the HTTP service. `entity-links` was refused in A and skipped by flag in B, so that stage is shown for neither. B 2 core was not loaded (W2-2). |
| A3 | Per run: time per stage, resource use, cost, differences between scales | Met, with limits | Per-step times (`derived/emr-steps.csv`); CloudWatch EMR series for A, B2, B4 in the collection folders; YARN and container logs for B; estimated EMR cost; section 4. No Spark event log or GC data; A's YARN logs were not read. |
| A4 | Enrichment: how the subset was chosen and actual coverage per source | Stated; not met as an AWS-run measurement | Both AWS runs are `dblp-only`; no enrichment was used in them. Offline slice coverage (`datasets/coverage/enrichment-coverage.md`, "enrichment coverage of the run's slice (Phase 5 fetch; the AWS run is dblp-only)"): OpenAlex joinable rate 99.92% of works with a DOI for tier-tiny and 99.96% for tier-small (71.35% and 72.39% of all works); Crossref is a sampled list (304 and 1,654 DOIs; not Crossref coverage); ORCID iDs on 52.96% and 53.12% of author mentions. The selection method is in that file. |
| A5 | At most 10k real `voyage-4-lite` vectors, count, method, ingestion and retrieval | Met, with a caveat on retrieval | 9,500 in total (section 9); tokens counted; retrieval through vector and fused modes of A's check and E. Retrieval quality is not measured here (Phase 16). The identifier `voyage-4-lite` is the approved one; this writer did not read the embed records. |
| A6 | Same 50k input, jar and configuration on two sizes, each fixed; time, utilization, cost; limits; "resource scaling" | Met in substance; the manifest's literal hash rule not met (cannot match by construction) | Section 4. Substance: same input, commit, image tag, jar, wrapper and bootstrap sha256, stage-argument files, EMR release and OS release, empty `Configurations`, instance type and EBS volumes; 2 and 4 core, each fixed with no policy; time, CloudWatch utilization and cost; limits of two points stated; called resource scaling. Literal rule: the B manifests (`exp-b-scale-2core.json:55-57`, `exp-b-scale-4core.json:56`) require `configurationHash` to be equal. It differs (`f68bad60…` against `216ddc10…`) because the hash covers the cluster ID, the filled stage arguments with their run paths, and the run label (`run-bounded-pipeline.sh:385, :388-395, :420-423, :333`). The pair therefore does not satisfy the pre-registered rule as written. The manifests were not changed. |
| A7 | ER gold-set counts, confusion matrix, P, R, F1, intervals | Not applicable to the Phase 15 runs | Phase 5 evaluation; the hard-negative count and F1 interval are computed at report time (Phase 16). |
| A8 | Gold set frozen; no tuning on held-out results | Not applicable to the Phase 15 runs; no breach recorded | `decisions.md` records no ER policy change in Phase 15. This writer did not diff `modules/entity-resolution`. |
| A9 | Exact model identifiers, configurations, API costs; Bedrock configurable; providers shown working | Partly met, stated | `claude-haiku-5-5` in all 96 E audit rows and the other audit rows (provider Anthropic; planner and synthesis calls; outcome ok in window 1). Token counts and estimated costs in sections 6 to 10 at the manifest `costBasis` ($0.10 and $0.50 per M tokens) and the Voyage price in a collection report. The Bedrock switch was not exercised in Phase 15. Billed API costs at Phase 16. |
| A10 | $25 ceiling (AWS before credits plus all API costs); tear down after each experiment | OPEN, a human decision at the gate. Not marked met. | Section 10. On the L11 basis (a), the projection is about $19.4 to $19.95 with tax, plus about $0.7 of model spend tracked separately; this basis excludes the Nov 21-22 accident ($27.86 pre-tax). On the instructor's wording, the whole-month bill was already $40.35 with tax before window 1 (`cost-log.md:7`). No record shows the instructor accepting the exclusion. Voyage and earlier-phase Anthropic spend are known unknowns. Teardown: the EMR clusters were not off whenever no pipeline step ran. A's cluster ran to about 18:55Z after its pipeline ended at 18:37:34Z; B 4 core's cluster ran to about 17:28Z after its pipeline ended at 17:00:19Z; the failed window-1 cluster billed idle from about 16:28Z (sections 10, 11). The runtime stayed up between C, D, E and F-api, and Neptune was stopped (not destroyed) for a break that ran about 7.3 h against a planned 3 h. |
| A11 | Local, fixture and real-AWS evidence apart; sizes, configurations, measurements, costs before and after credits, limitations | Partly met, by design | This summary reports only real-AWS runs with real DBLP data and says where fixtures appear (the provider-limit loopback fixtures, the derive script's synthetic test). Sizes, configurations and limitations are given. Costs before and after credits are not in this file (Phase 16). The 102k local run is not covered here. |

## 14. Reproducibility and integrity

- `experiments/results/phase-15/SHA256SUMS` covers the 12 files under `derived/`, in the form `<sha256>  <path relative to experiments/results/phase-15/>`. It does not cover this file: the human saves `summary.md` and may add its hash after saving.
- Raw results are immutable after collection. Their own `SHA256SUMS` files exist only for some folders (D's `load-cN/`, E's `load-MODE/`, F's `metrics/`, some collection folders); A, B2, B4, C and F-attempt run folders have none. The archive script skips extensionless `SHA256SUMS` files and rewrites bytes when redacting, so archived copies cannot be checked against the collection-time sums (section 0).
- No account ID, bucket name, ARN with an account number or key appears in this file or in `derived/`. The script scrubs bounded 12-digit runs, and the offline test checks that it does.
