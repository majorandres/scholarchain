# Phase 15 — window 2 runbook (B 2-core and 4-core on tier-small; runtime experiments C, D, E, F-api; demo) — FINAL

Final 2026-11-27. Prep commit ec167a2, pin commit 69d41a6 (all 10 manifests approvedCommit ec167a2, validator
--require-approved PASS, pushed, tree clean). L11 passed with the posted bill: about $19.7 with tax, margin about
$0.35 (cost-log.md). E runs exp-e-retrieval-modes-2rep unless the window is tracking under estimate when E starts
(the orchestrator recommends one at that point). Every AWS write is
yours, in a plain shell. Report at each step marked **report**. Carried rules (orchestrator-notes.md "Window-2 runbook
carry"): every preflight PASS comes as its own message; while a plan waits for its deploy, nothing edits the main
checkout (fixes go to a sibling worktree outside the repo folder, e.g. ~/scholarchain-w2fix); every smoke or health
command gets `--out-dir` under `$R`; `describe-cluster`, never `list-instance-groups`; `list-vectors` with
`--page-size`/`--max-items`, never `--max-results`; index names end in `-v1`; vector metadata runId uses colons
(`sc-run:v1:<hex>`), paths use dashes (`sc-run-v1-<hex>`).

## Decisions carried into window 2
- W2-1. **No repo writes from package.sh until the last EMR run (B-4core) has finished** (W1-3). E's topic questions are
  already committed (generated from Phase 14 run 8; unit selection unchanged since run 8), so no mid-window commit is
  planned. If B's export differs from run 8's (pre-E check below), E runs with the T group reported as unverified, or
  the human decides a commit after B-4core.
- W2-2. Only the 4-core B run is loaded into Neptune and embedded (decisions.md "Manifest decisions"). The runtime
  serves the smallest DatasetSnapshot runId, so Neptune must hold only B-4core's run (fresh Neptune; W1-2).
- W2-3. The loader uses `--skip-entity-links` (EntityLinkCache stays on Phase 14's ER run; no runtime reader).
- W2-4. **Cut order applied up front (the human, 2026-11-27):** D stops at c50 (no exp-d-query-load-c100, so no c50
  gate decision is needed; the c50 audit read is still saved as D's spend record); no worker F (exp-f-failure-recovery
  is not run; exp-f-api-task-stop, L10, stays); the demo folds into the end of window 2 (a few queries on the same
  runtime right before toggles-off, no separate setup). Still standing: runtime off during any fix expected to take
  more than about 1 h. Never cut the second B size, the 50k load or A6.
- W2-5. The human reads the posted bill in Cost Explorer before any window-2 plan; L11 must pass on that basis.
- W2-6. Agreed savings without a commit (the human, 2026-11-27): (a) tight runtime: plan runtime-on while B-4core runs,
  start C, D, E and F-api back to back, plan toggles-off during F-api; (b) B-2core to B-4core in one apply (the B-4core
  plan replaces the live 2-core cluster), no toggles-off cycle between them.
- W2-7. E variant: exp-e-retrieval-modes-2rep.json (2 repeats, 96 requests) is committed and pinned with the set; the
  human chooses E or E-2rep on the day from the bill (cut option c). The two are never pooled in the report.

## 0. Before the window — report
1. L11 with the posted bill (cost-log.md): project spend (bill minus the Nov 21-22 accident, with tax) + window 2's
   estimate (with tax) must be under $20. The orchestrator recomputes when you send the bill.
2. Anthropic prepaid balance (about $8.52, auto-reload off): read it in the Console; it must cover D (caps $2.10 +
   $2.25), E (about $0.5), C/F/demo (cents), and the smoke runs.
3. Clean tree at the pinned commit; `git rev-parse HEAD` is the pin commit; `git status --short` empty.
4. Setup: as window 1 step 0 (`R`, `P`, `X` under /tmp/claude-1001/phase-15-w2-*), clock offset `clock-offset-w2.txt`.
5. Read-only: Service Quotas L-1216C47A = 24 (B-4core needs 20 vCPU).

## 1. Package and upload — report
As window 1 step 1 at the new HEAD (new tag). tier-small sha256 check:
`aws s3 cp "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2" - | sha256sum`
-> expect 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128.

## 2. B-2core — report plan sha256/counts, then exp exit
```bash
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --emr-core-nodes 2 \
  --emr-primary-type m5.xlarge --name p15-w2-b2-on --out-dir "$P" --require-clean
```
Expect creates: EMR cluster (2 core, no scaling policy), security configuration, NAT, EIP, route (5 or 6 to add). After
my check and the preflight PASS: deploy `--no-push`, then the describe-cluster check (WAITING; MASTER 1, CORE 2,
requested = running; no TASK group; `get-managed-scaling-policy` empty), then straight away:
```bash
export AWS_PROFILE=scholarchain SCHOLARCHAIN_PACKAGE_RECORD="$R/package-record.json" \
  SCHOLARCHAIN_EXP_EMR_NODE_HOURLY=0.24 SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR="$X"
bash scripts/run-experiment.sh --manifest experiments/manifests/exp-b-scale-2core.json --check-only
bash scripts/run-experiment.sh --manifest experiments/manifests/exp-b-scale-2core.json --approved-ceiling-usd 2 \
  2>&1 | tee "$R/exp-b2-stdout.log"; echo "exp-b2 exit=$?"
```
Then experiment-engineer's read-only collection (as window 1 step 4).

## 3. B-4core — report plan sha256/counts, then exp exit
```bash
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --emr-core-nodes 4 \
  --emr-primary-type m5.xlarge --name p15-w2-b4-on --out-dir "$P" --require-clean
```
If B-2core's cluster is still live, this plan replaces it (core 2 -> 4, and the known os_release_label replacement);
if it has auto-terminated, the plan creates a new cluster. Either way: no scaling policy, CORE 4. After my check and
the preflight PASS: deploy `--no-push`; wait until CORE requested = running = 4 (the runner refuses before that); then
`run-experiment.sh --manifest experiments/manifests/exp-b-scale-4core.json --approved-ceiling-usd 3`.
Then the collection, then:
- **B overlap (before B's embed):** count B's paper-abstract entityIds that are among A's embedded 2,000 (the first
  2,000 lines of A's paper-abstract.jsonl, byte order). B can write 3,000 new papers only if the overlap is at most
  1,000 (after rejects). Read-only; the orchestrator gives the exact command with B's run ID.
- **Pre-E check (E manifest vectorBudget.preECheck), corrected 2026-11-27 (decisions.md "Pre-E check correction"):**
  ~~sha256 equals 616a823a...~~ (cannot match across runs: each line carries its runId). Instead: (1) B-4core's set of
  4,000 researcher-profile entityIds equals run 8's set; (2) the 8 T targets in the header of
  load-tests/questions-e.txt are present once each with window "all". If run 8's file is gone or the sets differ, E's
  topic group is reported as unverified (W2-1).

## 4. Runtime on (EMR off) — report plan sha256/counts; deploy exit 5 expected
`plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large --name p15-w2-runtime-on --require-clean`;
after my check and the PASS: deploy with `--smoke-health-only` (image push), expect exit 5 (empty Neptune).

## 5. Loader and embeds for B-4core — report each
Variables and helpers as window 1 step 6 (run_task with the "None" guard; logs with the 3 h window and the 12-digit
mask). GRAPH_RUN = B-4core's runIdsFound[0]. Loader (fresh run, one call):
`command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune","--skip-entity-links"]`, timeout env 10800.
Expect `load#dynamodb#entity-links: SKIPPED-BY-FLAG`, vertices/edges/verify LOADED, exit 0; health exit 0.
Embeds (worker task), in this order:
1. researcher-profile: `["run","--units",".../researcher-profile.jsonl","--max-units","4000"]`
2. paper-abstract: `["run","--units",".../paper-abstract.jsonl","--max-units","3000"]`
Read each summary (written, skipped, rejected, notReached, unitCapOnly, stopReason). Then the vector counts per index
for B's runId in colon form (window 1 step 6 command with the index name changed).

## 6. Smoke, E's visibility listing
Smoke with a B question (e.g. Radu Timofte, `--out-dir "$R/smoke-p15-w2"`). Then the human-run listing of
researcher-profile-v1 (and paper-abstract-v1) with `--return-metadata --page-size 1000 --max-items 5000`, filtered on
B's colon runId; save it; check the 8 T keys are present.

## 7. Experiments on the runtime — report each exit
Order (W2-4 cuts applied): C, D (levels 1, 10, 50), D's spend read (read-only audit scan, saved outside the repo), E,
F-api (L10; the stop-task is yours from the printed block, 150 s gate), demo queries, then step 8.
- C: `run-experiment.sh --manifest experiments/manifests/exp-c-embedding-backlog.json --approved-ceiling-usd 1`
- D: `... exp-d-query-load.json --approved-ceiling-usd 3` (no c100 in window 2: recorded as cut by the cut order, with
  the reason, in the Phase 15 report)
- E: `... exp-e-retrieval-modes.json --approved-ceiling-usd 2`
- F-api: `... exp-f-api-task-stop.json --approved-ceiling-usd 1.5`
- Not run: exp-d-query-load-c100, exp-f-failure-recovery (cut order).
  - Outcome (2026-11-28, orchestrator note): Experiment F of record is exp-f-api-task-stop (prompt.md L10). It ran in
    window 2: attempt 1 was a runner fault with nothing stopped; attempt 2 PASSED
    (run-20261128T033117Z-60cd923344d3; agent-report-experiment-engineer-exp-f-api-collection.md).
    exp-f-failure-recovery, the optional worker part kept under the F versus L10 decision (decisions.md, 2026-11-26),
    never ran. Demo item 21 points to F-api (docs/demo-script.md, documentation-engineer).
- Demo: 3 to 5 queries with `smoke-test.sh --question ... --out-dir "$R/demo-..."` on the same runtime.
A provider-limit stop (exit 10 in the client) is a recorded result for D and E, not a failure.

## 8. End of window 2 — report
Collections, toggles-off plan (destroys only), preflight PASS, deploy `--no-push`; then archive-evidence.sh for both
windows (no EMR run follows, so repo writes are allowed again).

Estimate (pre-tax): about $5.6 with the cut order applied (cost-log.md); about $6.4 with tax.
