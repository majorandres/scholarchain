STATUS: BLOCKED-ON (partial; manifests prepared and valid; two items wait on others, see below)
OWNER: experiment-engineer
WORK ORDER: Phase 15 preparation, the experiment manifests (decisions A, B, runner, vector budget L4, D, C, E, F, enrichment coverage, approvedCommit, validation).

FILES CREATED:
- experiments/manifests/exp-b-scale-2core.json
- experiments/manifests/exp-b-scale-4core.json

FILES MODIFIED:
- experiments/manifests/exp-a-baseline.json (rewritten)
- experiments/manifests/exp-b-burst.json (marked superseded, placeholder commit; see B)
- experiments/manifests/exp-c-embedding-backlog.json
- experiments/manifests/exp-d-query-load.json
- experiments/manifests/exp-e-retrieval-modes.json
- experiments/manifests/exp-f-failure-recovery.json
- experiments/runners/emr-pipeline.sh

COMMANDS RUN: Read, Grep-style `grep`/`sed`/`ls`/`git status` (read-only); `[[ tier-tiny =~ ^tier-[a-z]+$ ]]`; `python3 -B -I experiments/scripts/validate_manifests.py`; `bash scripts/run-experiment.sh --help`; `bash -n experiments/runners/emr-pipeline.sh`. No AWS call, no run, no commit. One Bash edit attempt was blocked by the guard (F1, the text `--profile NAME` in a sed command); I did not retry and used the Edit tool instead.

TEST RESULTS: not run (no sbt; no source change).

VALIDATION RESULTS:
- validate_manifests.py: "RESULT: PASS 8 manifest(s) valid", exit 0. All eight show the NOTE that approvedCommit is the placeholder. Sum of hard ceilings 17.75 USD (limit 25).
- `scripts/run-experiment.sh --help` printed its usage (exit not separately checked). I did not run `--check-only` (needs a clean, committed tree).
- `bash -n experiments/runners/emr-pipeline.sh`: syntax ok.
- `tier-tiny` passes the runner's `^tier-[a-z]+$` check (bash regex match confirmed). run-bounded-pipeline.sh accepts lower-case letters, digits and hyphens.

Per manifest (limits, cost, cap):
- exp-a-baseline: slice tier-tiny (10,000 works, sha a37c46b7..., rule dblp-subset-v3), dblp-only, m5.xlarge, limits 2..2, estimate $0.55, ceiling $1.50, durationCap 5400 s (the runner's pipeline timeout is then 4800 s; 1.5 h x $0.83 = $1.25 < ceiling).
- exp-b-scale-2core: tier-small (56,345), limits 2..2, estimate $0.83, ceiling $2.00, cap 5400 s.
- exp-b-scale-4core: tier-small, limits 4..4, estimate $1.12, ceiling $2.00, cap 4800 s (1.33 h x $1.35 = $1.80 < ceiling; chosen so the cap fits the ceiling; this means the two B runs have different pipeline timeouts, 4800 s and 4200 s. The 2-core timeout of 4800 s is higher. Please confirm you accept different caps; the alternative is 5400 s for both and a ceiling of $2.50 for the 4-core run.)
- Cost text: m5.xlarge $0.24 per node-hour including the EMR fee, EBS about $0.02 per node-hour, NAT $0.05 per hour; old m5.large and ER-heap text removed from A. Dependencies updated: tier-tiny upload by the human (not uploaded yet), package once at the final HEAD, plans with `--emr-core-nodes 2|4` (analytics off between B sizes), approvedCommit second step.

DECISIONS APPLIED
- A: pinned 2..2, no put needed (the plan pins the policy). `SCHOLARCHAIN_EXP_SET_SCALING` is removed from A's and B's requiredEnvironment; `SCHOLARCHAIN_EXP_EMR_NODE_HOURLY` is added (names only; the schema allows it) and its value 0.24 is recorded in `configuration.runCommandEnvironment`. Run commands must set `SCHOLARCHAIN_EXP_EMR_NODE_HOURLY=0.24`.
- B: two manifests, ids and outputPrefix equal to the file names, framing "resource scaling (A6), not elasticity", runner mode label `scale`, same slice/profile/stage args. `configuration.comparisonRule` lists commit, artifactSha256, stageArgumentFileSha256, configurationHash and dataset, and the rule that the pair is not a comparison if any differs. The limits of only two sizes are stated (one speed-up ratio, no curve, single runs, fixed overhead, the 20 to 30 percent figure is an estimate).
- exp-b-burst.json: I could not delete it (no delete tool, and law 2/4). I did not delete it. I marked it "SUPERSEDED, DO NOT RUN" in the title and set its placeholder commit, so it can never be run and so `set-approved-commit.sh` (which refuses when any manifest lacks the placeholder) works. My proposal under L2 is that you remove it (`git rm`) in the commit batch: it was never run, so no raw result is lost, git history keeps it, and a committed manifest of a design that was replaced (tier-main, 2..4, burst) invites a wrong run and adds $3.00 to the ceiling sum. If you prefer keeping it, it can stay as it is now.
- Runner (emr-pipeline.sh): I did fix the default `SCHOLARCHAIN_EXP_EMR_NODE_HOURLY` from 0.12 to 0.24 and its comment, replaced the stale m5.large/8 GiB ER-heap comment with the m5.xlarge/K9 text, added the accepted mode label `scale` (a label in context.json only; `burst` still accepted), and updated the usage text. The commands still set the variable explicitly. Behavior otherwise unchanged. (This changes the runner, so it needs review with the batch.)
- Vector budget (L4): `configuration.vectorBudget` in A, both B, C, D, E and F. A cap 2,000; B cap 7,000 on ONE run: I proposed the 4-core run (it runs second, so its output is the final loaded graph; you can switch it before the first load, then move the block). The 2-core run is recorded as `embeddedAndLoaded: false`, `thisRunEmbedCap: 0`, not loaded into Neptune and not embedded (S3 Vectors keys are not run-scoped, D4). Reserve 500: C uses 0, F up to 200 (leaves 300 for the demo), D and E store 0 (they make Voyage query calls only, which are not stored vectors, an assumption stated in the manifests). `embedCapFlag: "PENDING storage-engineer"` is in A, both B (and F's block says to set 200 once the flag exists). Note a tier-small run exports about 9,550 units, so the 7,000 cap embeds only part of them.
- D: the model spend cap is in `configuration.llmSpendCap`: per-level request caps 20/60/200/300 (580 total, enforced by load-client.sh --max-requests), per-query worst case $0.0075, `llmCostCeilingUsd` 4.35 (expected $1.45). The ceiling is the product, recorded not metered; a tighter ceiling needs smaller request caps (your decision). Stop rule recorded in `configuration.stopRule` (stop after the 50-client level if window 2 tracks over; stopping is a recorded result). The runner has no budget check: the human interrupts after the c50 level (20 s pause between levels); what an interrupt leaves in the run folder is untested. D is on Neptune db.r6g.large in window 2: recomputed $0.3287 + $0.025 + $0.05 = $0.4037/h ($0.43 with a second api task, no T4g surcharge); estimate $1.95 to $1.89, ceiling stays $5.50 (computed worst case $5.22). Dependency added for the signed plan with `--neptune-instance-class db.r6g.large`.
- C: purpose already said no consumer; I added `configuration.framing` (L7 scaling-policy test; cites infra/terraform/modules/runtime_compute/variables.tf:89-91, "No module consumes that queue") and a vector block with use 0 by design, inside the 500 reserve. No other change.
- E and F: fit the reserve; no manifest limit changed. E: 0 stored vectors (query embeddings only). F: up to 200 vectors, inside the reserve.
- Enrichment coverage (A4, D2): each A and B manifest has `configuration.enrichmentCoverage` with the label "enrichment coverage of the run's slice (Phase 5 fetch; the AWS run is dblp-only)", source datasets/coverage/enrichment-coverage.md, and the Joinable-rate figures copied from that file (tier-tiny 99.92% of works with a DOI, 71.35% of all works; tier-small 99.96% and 72.39%). I did not read the whole file, only the slice and OpenAlex tables and the Crossref and ORCID headings; the rows cited are the OpenAlex ones.
- approvedCommit: it was a35a919 in all six old manifests. `set-approved-commit.sh` refuses if ANY manifest lacks the placeholder, so I set the placeholder (forty zeros) in ALL eight manifests (the three new/changed ones and the C, D, E, F, burst ones). This is the only field the script touches: `"approvedCommit"` in every file under experiments/manifests/*.json (sed replacement of the placeholder with the SHA); nothing else. I did not set a real value. If exp-b-burst is `git rm`'d, the script still works on the other seven.

ASSUMPTIONS: Per-run durations and costs are estimates from the planning report (run 8 timings) and README prices, not measurements. The 4-core run is the embedded B run (my proposal). The cap values (A 5400 s, B 5400/4800 s) are my choice within the stated 3600 to 5400 for A. Quoting coverage numbers copied from datasets/coverage/enrichment-coverage.md as of now (the file is untracked and may be regenerated by dataset-engineer).
RISKS: (1) The embed-cap flag name and its test are not available, so embedding is gated until storage-engineer reports; the manifests carry the PENDING field. (2) D's LLM ceiling is not metered at run time and the stop rule is a human interrupt with untested behavior. (3) B's two sizes give one ratio only. (4) The tier-tiny file is not uploaded; the dataset manifest still says so. (5) The runner default change (0.12 to 0.24) is a code change to review. (6) F1 blocks any agent from running these scripts with a `--profile` argument; I ran only `--help`.
MANUAL ACTION REQUIRED: (a) Send me the embed-cap flag name when storage-engineer finishes, so I replace the PENDING fields (A, both B, F, and a possible C note). (b) Decide: keep or `git rm` exp-b-burst.json; the 4-core vs 2-core embedded run; B caps 4800/5400 s; D's llmCostCeilingUsd 4.35. (c) After the commit batch: `experiments/scripts/set-approved-commit.sh <sha>` and commit it. (d) Upload tier-tiny, package once at the final HEAD.
BLOCKED-ON OWNER: storage-engineer (embed cap flag name and the enforcement test); human (the four decisions above).
BLOCKED-ON EVIDENCE: `embedCapFlag: "PENDING storage-engineer"` in experiments/manifests/exp-a-baseline.json, exp-b-scale-4core.json, exp-b-scale-2core.json, exp-f-failure-recovery.json. The human's rule: no embedding before the cap location and its stop-before-Voyage test are shown.
NEXT GATE: code-reviewer review of the experiments/** change set; human commit batch; then the second step (set-approved-commit.sh); then `run-experiment.sh --check-only` per manifest.

Run record: no run. approvedCommit placeholder in all manifests; commit SHA, dataset snapshot (dblp.xml.2026-11-01; tier-tiny sha a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739, tier-small sha 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128), Region (us-east-1 default, recorded by run-experiment.sh), run IDs and times are set at run time.
Raw result locations: none (nothing was run).
Observed measurements: none beyond the validation output above.
Failed runs: none.

---
Orchestrator notes (not part of the agent's report):
- The code review of experiments/** waits for storage-engineer's cap flag, so the manifests are reviewed once,
  complete.
- Four decisions go to the human with the orchestrator's recommendations (in the next human message):
  (1) `git rm` exp-b-burst.json in the commit batch; (2) embed and load the 4-core B run; (3) the same duration cap
  for both B runs (5400 s, 4-core ceiling $2.50), because A6 asks for identical configuration and a different
  pipeline timeout is a configuration difference even if it never binds; (4) keep D's ceiling at $4.35 with the
  c50 stop rule.

## Follow-up report (the human's manifest decisions and the --max-units flag), verbatim

STATUS: COMPLETE (the follow-up items are applied; the embed cap code itself is not verified, and D's c50 stop has a gap for the human, see RISKS)
OWNER: experiment-engineer
WORK ORDER: Phase 15 manifests follow-up (human "Manifest decisions", docs/agent-runs/phase-15/decisions.md:54-61). This follow-up came after my first report. It supersedes that report where they differ (B caps, B 4-core ceiling, embedCapFlag, D stop rule).
FILES CREATED: none
FILES MODIFIED: experiments/manifests/exp-a-baseline.json, experiments/manifests/exp-b-scale-2core.json, experiments/manifests/exp-b-scale-4core.json, experiments/manifests/exp-d-query-load.json, experiments/manifests/exp-f-failure-recovery.json (exp-b-burst.json, exp-c, exp-e unchanged in this round)
COMMANDS RUN: read-only `grep`, `sed`; `python3 -B -I experiments/scripts/validate_manifests.py`. One Bash call was blocked by the guard (X1: `$` in a grep pattern); I used a plain pattern and did not retry that form. No AWS, no run, no commit.
TEST RESULTS: not run (manifests only).
VALIDATION RESULTS: validate_manifests.py: "RESULT: PASS 8 manifest(s) valid", exit 0, all eight with the placeholder-approvedCommit NOTE. Sum of hard ceilings: 18.25 USD (limit 25). After the human's `git rm` of exp-b-burst.json the sum drops by its $3.00 to 15.25 USD. No manifest contains the word PENDING now.

Changes by decision:
1. exp-b-burst.json left as is (superseded, placeholder); the sum above shows before and after the `git rm`.
2. 4-core B run is the embedded one (cap 7,000, loaded into Neptune); 2-core run is EMR-only (`embeddedAndLoaded: false`, `embedPerRunValue: 0`, "never passed to EmbedMain").
3. Both B runs durationCapSeconds 5400. exp-b-scale-4core: ceiling $2.50, estimate unchanged $1.12; costBasis recomputed (5400 s = 1.5 h x $1.35 = $2.03 under the ceiling) and purpose text updated. Pipeline timeout is now 4800 s for both.
4. D: per-level caps 20/60/200/300 and the $4.35 ceiling kept. `configuration.stopRule.rule` now holds the human's rule verbatim. Ledger recorded in `stopRule.ledger`: the rag-audit records of the window (one per question), exported by `scripts/archive-evidence.sh --export-dynamodb`; tokens are `AuditTokens(input, output, budget, semanticQueryEmbedding)` at modules/core/src/main/scala/org/scholarchain/core/AuditRecords.scala:94, filled at modules/rag/src/main/scala/org/scholarchain/rag/Audit.scala:178 from sums at Audit.scala:114-115. Computation written out: spendSoFar = sum(input x $0.10 + output x $0.50) / 1e6 (prices are the costBasis assumption, human to confirm); costPerRequest = spendSoFar / records (280 expected after c1, c10, c50); projection = costPerRequest x 300; compare with the course total in Cost Explorer and docs/agent-runs/phase-14/cost-log.md (L11 limit and "rest of window 2's estimate" are the human's; no file in experiments/** holds them).
5. Embedding cap: `embedCapFlag: "--max-units"` in A, both B, F (C, D, E say not applicable). Per-run values: A 2000, B-4core 7000, B-2core 0 / not run, F 200, demo 300 from the reserve (`demoFromReserve` in F). `workerOverride` shape recorded as given (with the value filled in for A and F, `<N>` for B). Exit behaviour recorded (cap-only stop exits 0 with "unit cap reached ..." and notReached > 0; any other stop exits 1; marked as storage-engineer's change in progress). Units files: A embeds researcher-profile.jsonl (one index, first 2,000 lines; reason: the demo and questions are about researchers); B-4core embeds two single-index runs whose caps sum to 7,000: researcher-profile with --max-units 4000 (whole file) and paper-abstract with --max-units 3000 (its first 3,000 lines), because no single index holds 7,000 units (run 8: 4,000 lines each) and the cap is per EmbedMain run; community, path and topic-institution units (about 1,550 of 9,550) are not embedded; F uses a single-index units file of about 200 lines.

ASSUMPTIONS: The per-index line counts are from run 8 (tier-small), not measured for tier-tiny; for A's file the manifest says the whole file is embedded if it has under 2,000 lines. The unit-file choices are my proposal and are not checked against the cap code, which rag-engineer and storage-engineer have not reported. Model prices in D's computation are the earlier cost-basis assumption.
RISKS: (1) D's c50 stop cannot be executed inside the runner: load-tests/query-load.sh pauses 20 s between levels, too little to read the ledger and compute. I did not change the runner arguments (the human kept four levels). The human must either interrupt at c50 by default (c100 then needs its own approved run) or approve a manifest change to levels 1,10,50 plus a second manifest for c100. The manifest says so under stopRule.mechanism. What an interrupt leaves in the run folder is untested. (2) The audit records give tokens, not billed dollars; whether the export is available within minutes was not checked. (3) Embedding stays gated until the --max-units code and its stop-before-Voyage test are reported and reviewed. (4) B-4core uses two EmbedMain runs, each with its own required cap; a mistaken larger value would exceed the L4 budget, so the human should check each command against the manifest.
MANUAL ACTION REQUIRED: (a) Decide the D c50 mechanism (risk 1). (b) `git rm experiments/manifests/exp-b-burst.json` in the commit batch. (c) After the commit: `experiments/scripts/set-approved-commit.sh <sha>`; it changes only the `"approvedCommit"` value in every file under experiments/manifests/*.json. (d) Tell me the exact final names if the --max-units behaviour differs from what is recorded.
BLOCKED-ON OWNER: none for this round (human decision pending on risk 1).
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer on the experiments/** change set; human commit batch; set-approved-commit.sh; `scripts/run-experiment.sh --manifest ... --check-only` per manifest.

Run record: no run; approvedCommit placeholder in all manifests.
Raw result locations: none.
Observed measurements: none beyond the validation output.
Failed runs: none.

## Follow-up 2 (D split into levels 1/10/50 and c100), verbatim

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 D follow-up ("D split", human decision 2026-11-26): split D into exp-d-query-load (levels 1, 10, 50) and exp-d-query-load-c100.
FILES CREATED: experiments/manifests/exp-d-query-load-c100.json
FILES MODIFIED: experiments/manifests/exp-d-query-load.json (rewritten)
COMMANDS RUN: read-only `sed`, `grep`; `python3 -B -I experiments/scripts/validate_manifests.py`; `bash scripts/run-experiment.sh --manifest experiments/manifests/exp-d-query-load-c100.json --check-only` (no AWS call). No run, no commit.
TEST RESULTS: not run (manifests only).
VALIDATION RESULTS:
- validate_manifests.py: "RESULT: PASS 9 manifest(s) valid". Sum of hard ceilings: 18.75 USD (limit 25). After the human's `git rm` of exp-b-burst.json (3.00): 15.75 USD.
- run-experiment.sh --check-only on the new manifest passed STEP 1 (preflight) and STEP 2 first reached git, then stopped with "RESULT: REFUSED the manifest is not tracked by Git", which is the expected refusal for an uncommitted file. So the script treats it as a normal manifest (no per-id special-casing; grep of scripts/*.sh and runners/lib.sh finds no reference to exp-d or exp-b ids). It will pass only after commit and set-approved-commit.sh.
- load-tests/query-load.sh accepts one level: `--levels 100 --max-requests 100` style arguments, the count check only needs equal list lengths; the duration check is 1 x (120 + 90 + 30) + 300 = 540 s (<= cap 1800); the 3-level check is 1,020 s (<= cap 2400). Level must be <= the manifest's maxConcurrency (50 for D, 100 for c100). The inter-level `sleep 20` is skipped for the last level.

What changed:
- exp-d-query-load: levels 1,10,50, caps 20/60/200 (280 requests), maxConcurrency 50, durationCap 2400 s, metrics without load-c100, estimate $1.14 (LLM $0.70 typical + Voyage $0.01 + 1 h x $0.43 Neptune db.r6g.large window), ceiling $3.00, LLM ceiling $2.10.
- exp-d-query-load-c100: level 100, cap 300, maxConcurrency 100, durationCap 1800 s, same API, question file, request body and configuration; estimate $0.98 (LLM $0.75 + Voyage $0.01 + about 0.5 h of window x $0.43 = $0.22), ceiling $3.00, LLM ceiling $2.25. Placeholder approvedCommit.
- LLM ceilings split $2.10 + $2.25 = $4.35 total (also recorded as `pairTotalLlmCostCeilingUsd`).
- Ceilings: each manifest carries its own infrastructure margin, so the pair is $6.00 against the former single $5.50 (+$0.50); the manifests state this. If you want the pair held at $5.50, the alternative is $2.75 for each, but D's computed worst case is $2.97, so I did not do that.
- Both manifests record under `configuration.gate`: the c50 check with the human's stop rule verbatim, the ledger and the computation I wrote earlier (rag-audit records exported by archive-evidence.sh --export-dynamodb; AuditRecords.scala:94, Audit.scala:178 and :114-115; spend, cost-per-request x 300), that c100 runs only if the rule passes, the start-gap requirement (verbatim: start right after the c50 check, within a few minutes) with an instruction to record the gap, and the reporting rule (four levels as one experiment; c100 a separate run, its start time and the gap). The earlier "mechanism / 20 s pause" gap text is replaced, since the split solves it.
ASSUMPTIONS: Per-query costs and prices are the earlier assumptions (typical $0.0025, worst $0.0075). The c100 infrastructure share of 0.5 h and the cap choices (2400 s, 1800 s) are my estimates. The c100 duration cap was chosen well above the 540 s the runner needs.
RISKS: (1) Whether the audit records are exportable within minutes of c50 ending (to meet "within a few minutes") was not verified; it is stated in both manifests. (2) The $0.50 higher pair ceiling is for the human to accept. (3) The state of the API between the two runs is only comparable if nothing is redeployed in the gap; the dependencies say so. (4) The earlier open items (embed cap code, unit-file choices) remain as in my previous report.
MANUAL ACTION REQUIRED: Review the pair ceiling ($3.00 + $3.00); `git rm experiments/manifests/exp-b-burst.json`; after the commit, `experiments/scripts/set-approved-commit.sh <sha>` (changes only the `"approvedCommit"` value in every file under experiments/manifests/*.json, now nine files, or eight after the git rm); then `scripts/run-experiment.sh --manifest ... --check-only` per manifest.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer on the experiments/** change set, then the human commit batch.

Run record: no run; approvedCommit placeholder in all manifests. Raw result locations: none. Observed measurements: none beyond the validation output. Failed runs: none.

Orchestrator note: the pair ceiling ($3.00 + $3.00 = $6.00, +$0.50 over the old single D) goes to the human in the
commit batch summary; the LLM ceiling total is unchanged at $4.35.

## Repair round (review-report-experiments.md findings 1 to 10), verbatim

STATUS: COMPLETE (all ten findings repaired in experiments/**; three ceilings are raised and need your approval; finding 3's condition is only partly met, see below)
OWNER: experiment-engineer
WORK ORDER: repair the ten findings of the code-reviewer on the experiments/** set, with the human's decisions on findings 1 and 3 ("After the manifest review", docs/agent-runs/phase-15/decisions.md:67-76).

FILES CREATED: none in this round (earlier: experiments/manifests/exp-b-scale-2core.json, exp-b-scale-4core.json, exp-d-query-load-c100.json)
FILES MODIFIED (this round): experiments/manifests/exp-a-baseline.json, exp-b-scale-2core.json, exp-b-scale-4core.json, exp-c-embedding-backlog.json, exp-d-query-load.json, exp-d-query-load-c100.json, exp-e-retrieval-modes.json, exp-f-failure-recovery.json; experiments/runners/lib.sh, failure-recovery.sh, embedding-backlog.sh, emr-pipeline.sh. (git diff --stat for the tracked files: 10 files, 212 insertions, 88 deletions; the three new manifests are untracked.)
COMMANDS RUN: read-only grep/sed/git status/git diff --stat; `python3 -B -I experiments/scripts/validate_manifests.py`; `bash -n` on every experiments/runners/*.sh; `shellcheck -x` on lib.sh, failure-recovery.sh, embedding-backlog.sh, emr-pipeline.sh. No AWS, no run, no commit. Two Bash commands were blocked by the guard earlier (F1 `--profile` text in a sed; X1 `$` in a grep) and I did not retry them.
TEST RESULTS: not run (no sbt).
VALIDATION RESULTS:
- validate_manifests.py: "RESULT: PASS 9 manifest(s) valid". Sum of hard ceilings: 20.00 USD (limit 25). After the `git rm` of exp-b-burst.json (3.00): 17.00 USD.
- `bash -n`: ok for all runners. `shellcheck -x` on the four changed scripts: exit 0, no findings.
- Not run: run-experiment.sh --check-only (needs committed files).

Per finding:
1 (gate cost source). Replaced the archive-evidence export in D and c100 (`configuration.gate.ledger`) with a read-only `AWS_PROFILE=scholarchain-ro aws dynamodb scan` of the EvidenceBundle table (physical name from `terraform output -json dynamodb_table_names`, logical key EvidenceBundle, infra/terraform/envs/course/outputs.tf:5, or from SCHOLARCHAIN_DYNAMODB_TABLES; no literal name or account), filter `begins_with(query_id, 'sc-query:v1:') AND created_at BETWEEN startedUtc AND endedUtc` (the two values come from D's run-record.json, which run-experiment.sh writes at lines 220-224 in the run folder, default /tmp/scholarchain-experiments, outside the repo). The key prefix excludes evidence-item rows (sc-evidence:v1:..., sort key item#v1, DynamoPorts.scala:673-680). Output goes to /tmp/claude-1001/phase-15-records/exp-d-gate-audit-scan.json, with exp-d-gate-reconciliation.json and exp-d-gate-projection.json beside it (archived later with the window's evidence, human condition 1). Computation: jq over `.Items[].bundle_json.S | fromjson | select(has("tokens"))`, spend = sum(input x 0.10 + output x 0.50)/1e6, per request = spend / n, projection = per request x 300, compared with the L11 course total (the human's). Condition 2: D's requests cannot be identified by id, because the load client's Idempotency-Key (load-client.sh:193, :213) is not in the audit row; so identification is by TIME from D's requests-w*.tsv, with a reconciliation nAudit <= nClient, exclusion by time, and the overlap stated; plus the procedure to send no other query between D's start and c100's start. Not verified: whether scholarchain-ro may Scan, and how soon an audit row is readable (stated in the manifests, with a fallback to the model provider's usage page).
2. F: experiments/runners/lib.sh `exp_ecs_run_job UNITS_URI LABEL MAX_UNITS` now requires a numeric third argument (refuses before any AWS call) and builds `["run","--units",URI,"--max-units",N,"--progress"]`; task-launch.jsonl records maxUnits. failure-recovery.sh has a required `--max-units M` passed to both runs; the F manifest runner is now `... "--max-units", "200"`, and its dependencies wait for the cap (flag in the image, test shown) like A and B. embedding-backlog.sh (the other caller, used by no manifest) got the same required `--max-units`.
3. A/B vector collision (human: A 2,000 paper-abstract; B-4core researcher-profile 4,000 + paper-abstract 3,000). Verification, read-only: the vector key is documentType:entityId:window (Vectors.scala:72-73, SemanticUnit.scala:32) with no run ID; a key with the same text hash and model is skipped (EmbeddingQueue.scala:489-491), a different text hash is rejected "key reused with different text" (:501). The paper text (PaperTemplate, Templates.scala:241-307) is built from title, year, venue, type, up to 8 author display names with the total, topics, team size, sources and year conflict; it contains no runId, selectionRank or selectedAuthors (those are unit fields, SemanticUnits.scala:446-517, not rendered), no metrics and no window values. CONDITION STATUS: met for run IDs and metrics, but NOT proven in full: the authors' displayName comes from the researcher table (SemanticUnits.scala:170-171; CanonicalBuilder.scala:160-176, minimum over the cluster), so a paper whose authors are clustered differently in the 10k and the 56k slice gets a different text hash and is rejected in B (A's version is kept; it is recorded as a reject, not a failure). I did not measure how many. I applied your decision with this residual stated in exp-a-baseline.json `runIndependenceCheck`; if you read that as "not run-independent", say so and I revert the unit-file choice. Also fixed: the "first N lines, deterministic" claim now says the cap hands at most N units to the embedding port in input order and that skipped and rejected units do NOT count (EmbeddingQueue.scala:120-121, trim at :526-544), so B's paper-abstract run skips A's papers at no cost and embeds the first 3,000 other valid units; and the "loading both would double count" note (2-core and 4-core) is corrected: keys are not run-scoped, so a second B load would skip or reject units, not add vectors; the single load is for one consistent Neptune/DynamoDB state and the budget.
4. A: the "optional" wording is removed; A MUST go through Neptune, DynamoDB, S3 Vectors and the HTTP service (L3, L12, A2); the dependency says so.
5. A and B-2core/4core: the dataset note now says the pipeline record's `dataset` holds only manifestSha256, dblpSnapshotLabel and tierMainInputSha256 (run-bounded-pipeline.sh:509, the last is the manifest's tier-main value), and that the slice file's checksum is verified by the human by reading the uploaded object back read-only and comparing its sha256 (result noted outside the repo). Not verified: that the ro profile may read the raw bucket.
6. A and both B: "package once" holds only if nothing is committed or archived into the repo between A and the B runs (clean tree and package tag = HEAD, run-bounded-pipeline.sh:175, :191); records and evidence stay in /tmp until the last EMR run. The B comparison now lists `slice` and `profile` as well, so seven fields (commit, artifactSha256, stageArgumentFileSha256, configurationHash, dataset, slice, profile); A vs B differ in slice by design, the rule applies to the 2-core vs 4-core pair.
7. Window-2 cost recomputed at db.r6g.large ($0.4037 per hour, $0.43 with a second api task): C estimate $0.30 to $0.65, ceiling $0.75 to $1.00 (RAISED: worst case $0.79 exceeds $0.75); E estimate $0.53 to $0.79, ceiling $2.00 unchanged (worst recorded $1.94, thin margin); F estimate $0.15 to $0.25, ceiling $1.00 unchanged (about $0.33 worst).
8. Chose option (b), rename: `perQueryWorstCaseUsd` becomes `perQueryWorstRecordedUsd` ($0.0075) and `llmCostCeilingUsd` becomes `llmSpendLimitUsd` (D $2.10, c100 $2.25; total $4.35 as you approved). The true bound is recorded as `perQueryTokenBudgetBoundUsd` 0.0291: llm.maxTokensPerQuery is 50,000 (scholarchain-defaults.conf:109; LlmCaller, Types.scala:55, check at :70-72, loose because it uses a characters/3 estimate), plus one call's overshoot of up to 8,192 output tokens (conf:110), all priced at the output rate: (50,000 + 8,192) x $0.50/1M = about $0.029, so $8.1 (D) and $8.7 (c100), $16.9 for 580. A runaway is controlled by the request caps and the c50 gate, not by that limit; the manifests say so. Your call on the reviewer's other option (raise the ceilings).
9. Ceilings recomputed with 0.15 h pre-runner time + the cap + 0.5 h idle auto-termination: A 2.15 h x $0.83 = $1.78, ceiling RAISED $1.50 to $2.00; B-2core $1.78 under $2.00, unchanged; B-4core 2.15 h x $1.35 = $2.90, ceiling RAISED $2.50 to $3.00. Both raises are marked "needs the human's approval" in the manifests. Estimates are unchanged (A $0.55, B-2core $0.83, B-4core $1.12).
10. emr-pipeline.sh usage text is fixed ("burst --profile"); I also checked the first-round edit that had removed the space.

ASSUMPTIONS: Prices as before (haiku $0.10 and $0.50 per M tokens, the human confirms). Window 2 is on db.r6g.large for C, E and F too. The 0.15 h pre-runner time is my estimate (cluster start about 4.5 min plus apply wait). File line counts for tier-tiny paper-abstract were not measured.
RISKS: (1) Finding 3's residual (entity-resolution-dependent display names) can cause rejects in B; they do not consume the cap, so B may embed fewer duplicates of A than expected but never exceeds 7,000. (2) The DynamoDB scan permission and the audit-row latency for the c50 gate are unverified. (3) Time-based identification of D's requests can only be exact if nothing else queries the API in the window. (4) The three raised ceilings (A $2.00, B-4core $3.00, C $1.00) exceed what you approved until you accept them. (5) The runners are code changes (lib.sh and two runners): review with the batch; shellcheck is clean but nothing was executed.
MANUAL ACTION REQUIRED: approve or reject the three raised ceilings and the rename in finding 8; decide whether the finding-3 residual is acceptable; `git rm experiments/manifests/exp-b-burst.json`; after the commit run experiments/scripts/set-approved-commit.sh <sha> (changes only the "approvedCommit" value in every file under experiments/manifests/*.json).
BLOCKED-ON OWNER: none (human decisions pending as listed)
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer second pass on experiments/**, then the human commit batch.

Run record: no run; approvedCommit placeholder in all manifests (9, or 8 after the git rm). Raw result locations: none. Observed measurements: none beyond the validation output. Failed runs: none.

Orchestrator notes on this round:
- The orchestrator verified the Scan permission read-only: `aws dynamodb scan --table-name
  scholarchain-course-EvidenceBundle --select COUNT --limit 5` with scholarchain-ro returned Count 5, ScannedCount 5.
  The table names carry no account number. Audit-row latency remains unverified.
- Human decisions requested: the three raised ceilings (A $2.00, B-4core $3.00, C $1.00), the finding-8 rename, and
  the finding-3 residual.

## Follow-up (manifests updated for the landed --max-units), verbatim

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: update the manifests for the landed `--max-units N` (rag-engineer report docs/agent-runs/phase-15/agent-report-rag-engineer-max-units.md); result rule from the summary fields; fill B-4core placeholders.
FILES CREATED: none
FILES MODIFIED: experiments/manifests/exp-a-baseline.json, experiments/manifests/exp-b-scale-4core.json, experiments/manifests/exp-f-failure-recovery.json
COMMANDS RUN: read-only `sed`/`grep`; `python3 -B -I experiments/scripts/validate_manifests.py`. No AWS, no run, no commit.
TEST RESULTS: not run.
VALIDATION RESULTS: validate_manifests.py: "RESULT: PASS 9 manifest(s) valid", sum of hard ceilings 20.00 USD (17.00 after the git rm of exp-b-burst.json). grep finds no remaining "is adding", "in progress", "<N>" or "PENDING" in experiments/manifests/*.json.
What changed:
- A and B-4core `embedCapFlagNote`: the flag is implemented (required for every run, digits only, flag only, a missing or bad value exits 2 before any client; EmbedMain.parseMaxUnits, then the storage queue trims before any pool.submit or port.embed; the EmbedMainSpec tests cited). Wording keeps the code review and the human's look at the stop-before-Voyage test as the gate before anything is embedded. The old "rag-engineer is adding it" and "storage-engineer change in progress" text is removed in A, B-4core and F (dependencies too).
- New `resultRule` in A, B-4core and F: read the run summary in the worker log (`maxUnits=N notReached=N unitCapOnly=B`, `stopReason=...`, embedded, written, skipped, rejected, failedUnits), not the exit code. Exit codes recorded: 0 complete or cap-only, 3 rejects > 0 and no failure, 1 failure, 2 usage. A: capped means exit 0, unitCapOnly=true, notReached > 0, stopReason "unit cap reached: maxUnits=2000 ...". B-4core: exit 3 for the paper-abstract run with rejects is an expected recorded result (not a failure); record skipped (A's papers), rejected and written; check that the two caps sum to 7,000. F: the stopped run may have no summary; the resumed run should show skipped > 0.
- B-4core placeholders filled: `workerOverride` with `<N>` replaced by `workerOverrides`, two concrete runs: run 1 researcher-profile `["run","--units","<researcher-profile units uri>","--max-units","4000"]`, run 2 paper-abstract `["run","--units","<paper-abstract units uri>","--max-units","3000"]` (container name "worker"). The units URIs stay placeholders for the human to fill.
ASSUMPTIONS: The summary lines appear in the worker log group that the F and backlog runners already capture; for B and A the human reads the log. I did not check `--progress` (still passed by exp_ecs_run_job) against the new usage text; rag's report does not say it was removed.
RISKS: (1) Per rag's report, units are selected in batch-fill order per index, so "first N" is not strict file order if a units file holds several indexes; the manifests already say to use single-index files. (2) The cap is per `run` invocation, so staying within 10,000 depends on the human's commands matching the manifests (A 2,000; B 4,000 + 3,000; F 200). (3) rag's report lists non-experiments files with the old `run` command (infra README :526, variables.tf:133, docs/data-lineage.md:196); the only one of mine, experiments/runners/lib.sh, was already fixed in the earlier round (`--max-units` required there).
MANUAL ACTION REQUIRED: none new (fill the units URIs at run time).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer second pass on experiments/** and load-tests/**; human commit batch.

Run record: no run. Raw result locations: none. Failed runs: none.

Orchestrator note: `--progress` is still in rag's usage text ("EmbedMain run --units <uri|path> --max-units <N>
[--fake-store <dir>] [--progress]"), so exp_ecs_run_job's command stays valid.

## Follow-up (second review pass N1 to N5, wording), verbatim

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: second review pass, N1 to N5 (wording-only), with the human's "Window-2 paper recall" decision (decisions.md:98-106).
FILES CREATED: none
FILES MODIFIED: experiments/manifests/exp-a-baseline.json, exp-b-scale-4core.json, exp-c-embedding-backlog.json, exp-d-query-load.json, exp-d-query-load-c100.json, exp-e-retrieval-modes.json, exp-f-failure-recovery.json
COMMANDS RUN: read-only sed/grep/jq; `python3 -B -I experiments/scripts/validate_manifests.py` (twice; see below); `jq empty` on every manifest; `git diff --stat`. No AWS, no run, no commit.
TEST RESULTS: not run.
VALIDATION RESULTS: The first run after my edits FAILED (3 manifests not valid JSON: I had written unescaped double quotes around "After the manifest repair round" in exp-a-baseline.json, exp-b-scale-4core.json and exp-c-embedding-backlog.json). I replaced them (no quotes) and reran: "RESULT: PASS 9 manifest(s) valid", sum of hard ceilings 20.00 USD (17.00 after the git rm of exp-b-burst.json); `jq empty` clean for all nine. Cumulative diff (git diff --stat, load-tests and experiments, tracked files): 13 files, 381 insertions, 107 deletions; the three new manifests exp-b-scale-2core.json, exp-b-scale-4core.json and exp-d-query-load-c100.json are untracked.
What changed:
- N1 (visibility): B-4core unitsFileChoice now says: skipped and rejected units do not count toward the 3,000 (EmbeddingQueue.scala:120-121, 526-544); B writes min(3,000, paper units in B's file - overlap with A - rejects) new B-tagged papers (run 8: about 4,000 paper units, so up to 3,000 if overlap plus rejects stay under about 1,000); a shortfall is reported, not made up; with restrictSemanticToRun = true (SemanticStage.scala:108-110, scholarchain-defaults.conf:167, no Terraform override) window-2 queries see only B-tagged vectors, so A's 2,000 papers (skipped or rejected-and-kept) are invisible in window 2 (E vector/fused, D, demo), the visible paper index is up to 3,000 (the earlier "up to 5,000" is removed), and A's L4 retrieval check is in window 1. After the runs record overlap (skipped), rejected, written (the visible count) and the profile count. exp-a-baseline.json runIndependenceCheck and vectorBudget.note carry the same visibility statement. exp-e-retrieval-modes.json vectorBudget gains `visibleVectors` (also the 500 Phase 14 run-8 community vectors are invisible) and `questionVisibility`: before E runs, read-only list the B-tagged keys (vector index metadata for B's run ID, or the entity IDs in B's paper-abstract and researcher-profile unit files), mark each question's entity as visible or not, and have E's report separate questions about invisible A-tagged or run-8 entities; the demo questions get the same check. Condition (b) check is described, not yet done.
- N2: both D manifests give the exact command: `scripts/archive-evidence.sh --phase 15 --label window2-d-gate --include /tmp/claude-1001/phase-15-records/exp-d-gate-audit-scan.json --include .../exp-d-gate-reconciliation.json --include .../exp-d-gate-projection.json` (plus the usual options), with the reason (only *-record.json is copied from --records-dir, archive-evidence.sh:194-198; --include at :223-226, copied under included/), `mkdir -p /tmp/claude-1001/phase-15-records` first by the human, the path kept for consistency with Phase 14, and the human recording the sha256 of the three files in the message to the orchestrator at decision time. "Not verified against the ro policy" is replaced by the orchestrator's verification (scholarchain-ro may Scan EvidenceBundle, COUNT query).
- N3: D (threshold) and c100 (signal) state that with per-client quotas of 3 to 4 the threshold-3 stop prevents little, that a provider 429 rate limit also triggers it and skips later levels, and that the report labels such a stop "model provider refusal or rate limit (closest signal)".
- N4: F's units file is now the collaboration-path file of the B run (50 lines in run 8, well under 200; the B-run count is not measured), not collaboration-community (Phase 14 embedded 500 community units of run 8, so keys may overlap); the dependency explains that a key overlap with other text makes EmbedMain exit 3, which the F runner counts as a failure (second_ok needs all exit codes 0), asks for a read-only check that none of the file's keys exist, and says the report classifies exit 3 as rejects, not a worker failure. F's exitBehaviour matches. Note: F's purpose text still says "about 200 chunks" (the cap stays 200); say if you want that reworded.
- N5: "needs the human's approval" and similar are replaced by "approved by the human 2026-11-26, decisions.md, After the manifest repair round" for A (title text and costBasis), B-4core (costBasis and purpose) and C (costBasis and purpose).
ASSUMPTIONS: The 500 Phase 14 collaboration-community vectors are tagged run 8 and therefore invisible (from your note and F's earlier text; not read from the index). A's skipped papers keep A's run tag (skipped units are not rewritten, EmbeddingQueue.scala:489-497).
RISKS: (1) The visible paper count after B depends on overlap and rejects, unknown until both runs finish. (2) The E and demo question visibility check still has to be performed. (3) F's collaboration-path count for the B run is unmeasured and its existence in B's export is assumed from run 8. (4) My unescaped-quote slip shows that every manifest edit must be revalidated; the final check passed.
MANUAL ACTION REQUIRED: none new. Before E and the demo, do the question visibility check; before F, the key-overlap check.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer third pass if wanted; then the human commit batch, then set-approved-commit.sh.

Run record: no run. Raw result locations: none. Failed runs: none (the one validation failure above was a JSON typo in uncommitted manifests, fixed).

Orchestrator note: third pass requested from code-reviewer with diff-experiments-r3.patch (975 lines).

## Follow-up (third pass R1 to R4, and the L10 check), verbatim

STATUS: COMPLETE (R1, R2, R3, R4 applied; one design mismatch with L10 is stated and needs your decision)
OWNER: experiment-engineer
WORK ORDER: code-reviewer third pass, R1 to R4, experiments/** only.
FILES CREATED: none
FILES MODIFIED: experiments/manifests/exp-e-retrieval-modes.json, exp-f-failure-recovery.json, exp-d-query-load-c100.json
COMMANDS RUN: read-only sed/grep/jq; `python3 -B -I experiments/scripts/validate_manifests.py` (twice); `jq empty` on all nine manifests. No AWS, no run, no commit.
TEST RESULTS: not run.
VALIDATION RESULTS: final: "RESULT: PASS 9 manifest(s) valid", sum of hard ceilings 20.00 USD (17.00 after the git rm of exp-b-burst.json); `jq empty` clean. One intermediate validation FAILED ("unknown key l10Alignment": I had put that note at the top level, which the schema forbids); I moved it into `configuration` and revalidated.
What changed:
- R1: exp-e questionVisibility step 1 no longer offers the unit-file alternative. B-tagged keys = keys whose vector metadata runId equals B's run ID, listed read-only from the vector index (S3 Vectors list-vectors with metadata). Written-key records are not available from the embed runs: the chunk manifest also lists skipped units under their old text (EmbeddingQueue.scala:489-497) and the reject file lists only rejected keys (EmbedMain.scala:454), so neither gives the B-tagged set (said in the manifest). "Check before E (unverified, the reviewer's assumption): that scholarchain-ro may list S3 Vectors metadata"; if not, the human runs the listing with the admin profile or E's report states that visibility was not checked.
- R2: exp-f purpose, datasetSnapshot.note, configuration (`chunks: 200` replaced by `units`) and vectorBudget.note now say about 50 collaboration-path units of the B run, with the cap staying 200 and not expected to bind; the snapshot note names the B-4core run's collaboration-path file.
- R3: new `interruptionRule` in F: with about 50 units the job is one Voyage batch (embedding.batchSize 128, scholarchain-defaults.conf:123) and stop-task comes 60 s after RUNNING, so run 1 may finish first. The report classifies the run "interrupted" only if (1) the first task did not exit 0 and (2) the recovery run wrote more than 0 units; otherwise it labels it "no interruption" (a recorded result, not a pass), even if the runner prints PASS. Options noted for the human, NOT changed: a smaller --stop-after-seconds (runner accepts 10 to 600) or a units file with more than 128 units (several batches).
- L10 CHECK, stated plainly (also in F's `configuration.l10Alignment`): exp-f as committed does NOT match L10 (docs/agent-runs/phase-15/prompt.md:87). L10 says the human stops ONE RUNNING API TASK with `aws ecs stop-task` during a light async load, recording the replacement time, readiness return, in-flight JOB_ABANDONED and an idempotent replay. exp-f tests a WORKER (embedding job) interruption and idempotent resume, not the api task, JOB_ABANDONED or readiness. Proposed minimal change (a design change, NOT made; your decision): keep exp-f as the worker part and add a second manifest, for example exp-f-api-task-stop, with a small runner that starts a light async load (load-client.sh --request-mode async, a few clients), stops one api task after N seconds (an AWS write the human runs), samples ECS desired/running/pending and the readiness endpoint every few seconds, and replays the in-flight idempotency keys; incident-responder writes the incident report. That is a new runner and manifest in my paths, plus a ceiling in the schema's 25 USD total (currently 20.00).
- R4: exp-e note "reads vectors embedded earlier" now says only the B run's are visible in window 2 (dropped "A and"); c100 "quotas of 3 to 4" is now "quotas of 3 requests" (300 over 100 clients). (exp-d-query-load.json keeps "3 to 4" because 200 over 50 clients is 4, which is correct.)
ASSUMPTIONS: S3 Vectors list-vectors with metadata is the way to list B-tagged keys; its availability to scholarchain-ro is unchecked. batchSize 128 applies to the worker's embedding calls (conf:116-123).
RISKS: (1) F as it stands may report "no interruption", and it does not cover the L10 api-task stop; the human decides on the proposed second manifest. (2) The visibility check depends on the ro permission above. (3) Revalidate after every edit; this round's one failure was a schema key in the wrong place.
MANUAL ACTION REQUIRED: decide on the L10 change (second F manifest and runner, or accept F as the worker-only experiment and say so in the report).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: your decision on L10; then code-reviewer if wanted; human commit batch; set-approved-commit.sh.

Run record: no run. Raw result locations: none. Failed runs: none.

Orchestrator notes: the human chose to add exp-f-api-task-stop (decisions.md "F versus L10"); routed to
experiment-engineer. scholarchain-ro can list the S3 Vectors bucket (list-vector-buckets returned one name, which
contains the account number and was masked in the orchestrator's output); listing vectors with metadata was not
tried, because it needs the bucket name in the command text; it stays a check before E.
