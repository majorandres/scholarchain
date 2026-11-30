# Phase 17 — final report (orchestrator)

Phase 17, "Documentation, final review and release". Part A ran 2026-11-23 in the worktree (Z13; merged as `fbf21a1`).
Part B ran 2026-11-29 in the main checkout, base `7fb89aa` (the Phase 16 hash-record commit; the code commit of this
release). Nothing is committed; the human commits by explicit paths. No agent made an AWS, Anthropic or Voyage call;
every AWS action in this phase was the human's (decision F). The decisions and the wave log are in
[`orchestrator-notes.md`](orchestrator-notes.md).

Status: **at the human gate (B4).** The final reviewer's check returned APPROVE (`review-report-3.md`). The human's
B4 edits are made except the video link (section 4); `human-gate.md` is drafted by the orchestrator for the human's
review. What is left is the human's: the video link, the review of the gate draft, the commit, the tag `v1.0`, the
push and `commit.txt`.

## 1. The spec's final gate, item by item

| # | Gate item | Result | Evidence |
|---|---|---|---|
| 1 | `sbt clean check` succeeds from a clean checkout | **PASS.** `git archive` copy of `7fb89aa` (the human, P17-H1), `sbt -batch clean check`, 2026-11-29 19:12:34Z to 19:54:18Z, exit 0. 2,775 tests (nine test tasks, one pass), 0 failed, 0 errors, 8 skipped, 1 ignored; contract tests 50 passed, 1 ignored. Equal to the Phase 16 clean checkout of `062bc7b` line for line. | [`agent-report-test-engineer-b3t.md`](agent-report-test-engineer-b3t.md); `logs/clean-checkout-check.log` (the human's copy; sha256 `cbd3920c…34da4` as reported) |
| 2 | Terraform validates, and the archived plan matches the deployed environment or the documented final state | **PASS.** `terraform fmt -check` and `validate` in bootstrap, envs/course and envs/emulator, and `terraform test` (5 and 4 passed), inside `scripts/check.sh` (B2) and in the README's literal form (B1-fill L11). Final state documented: after the cleanup of 2026-11-29 the course state holds 39 entries (13 evidence-module resources and 26 data sources); the state bucket is in the bootstrap stack; the post-cleanup read-only check found nothing else of the project running. | [`logs/replay/25-check.log`](logs/replay/25-check.log), [`logs/replay/L11-terraform.log`](logs/replay/L11-terraform.log), [`logs/cleanup/inventory-after.txt`](logs/cleanup/inventory-after.txt), [`logs/cleanup/post-cleanup-check.log`](logs/cleanup/post-cleanup-check.log) |
| 3 | README commands have been replayed | **PASS, with stated exceptions.** Local commands replayed by documentation-engineer in B2 and B1-fill (README section 11, rows L1 to L20; 30 logs). Not replayed, each with its reason in the table: `sbt fmt` (rewrites sources), the sbt form of the fixture service (needs about 15 more settings; replayed as a host process from the packaged jar instead), `run-experiment.sh --check-only` (refused on the dirty tree: the observed result), the Hadoop tier chain (needs the raw dump), Claude Code itself. AWS commands are documented from the human's Phase 14, 15 and 17 runs with their records (Z4). | README section 11; [`agent-report-documentation-engineer-b2.md`](agent-report-documentation-engineer-b2.md), [`agent-report-documentation-engineer-b1-fill.md`](agent-report-documentation-engineer-b1-fill.md); [`logs/replay/`](logs/replay/) |
| 4 | The bounded pipeline can be rerun | **Documented, not rerun in Phase 17.** The stack is destroyed and agents make no AWS call. The reruns on record: Phase 14 run 8 (39 m 21 s), Phase 15 A, B 2-core and B 4-core; Phase 16 group 7 compares the two 50k runs (unit files equal; S3 sizes differ in 18 of 40 leaves). A rerun needs a new apply and the README section 8.4 sequence. | `docs/evaluation.md` section 8; `docs/agent-runs/phase-15/final-report.md` section 1 |
| 5 | Query and evidence examples work | **PASS locally; recorded on AWS.** Local fixture service: `smoke-test.sh --local` 6 of 6 and the README `curl` (HTTP 200, VERIFIED) in Phase 17. AWS: Phase 14 smoke 6 of 6 and the Phase 15 demo (async query 8 of 8 claims VERIFIED; evidence and explain endpoints) before the toggles-off. | [`logs/replay/24-smoke-local.log`](logs/replay/24-smoke-local.log), [`logs/replay/L13-curl.log`](logs/replay/L13-curl.log); Phase 14 and 15 gates |
| 6 | Final reviewer returns APPROVE | **PASS: APPROVE** (`review-report-3.md`): all 18 re-review findings and P17-H8 resolved; the masked log clean; no `[P17 FILL` marker; every remaining marker a human step; 6 new non-blocking findings (1 MINOR: two plans' apply outcomes are recorded in Phase 15 deploy logs but left empty in the manifest; 5 NIT). Review (B3-r, two parts): Part A REQUEST_CHANGES (2 MAJOR, 6 MINOR, 10 NIT), Part B APPROVE (6 minor, 6 nit). One repair round done (documentation-engineer, incident-responder). Re-review (B3-r2, two parts): REQUEST_CHANGES, 3 MAJOR (two leftover markers; a partial account number in a cleanup log; the demonstration recording dates, P17-H8), 4 MINOR, 11 NIT; every earlier finding resolved or partly resolved. The human authorized one erratum (P17-H9, outside the repair-round count, the Phase 16 H-21 precedent) for all 18 findings and masked the log; a short code-reviewer check of only those changes gives the final verdict. | [`review-report.md`](review-report.md), [`review-report-2.md`](review-report-2.md), [`review-report-3.md`](review-report-3.md) |
| 7 | The cleanup script has been rehearsed in a safe environment | **PASS.** `cleanup.sh --list-only` with `scholarchain-ro`: PRECHECK 0 add, 16 change, 0 destroy; RESULT PASS list only; 150 DELETE, 13 KEEP; nothing in the evidence module. Then the real cleanup (the human, admin profile): RESULT PASS; 189 entries before, 39 after; "11 changed" against 16 planned (the other 5 bucket policies not confirmed identical; recorded as observed); "150 destroyed". | [`logs/cleanup-rehearsal.log`](logs/cleanup-rehearsal.log), [`logs/cleanup-final.log`](logs/cleanup-final.log), [`logs/cleanup/`](logs/cleanup/) |
| 8 | The release manifest is complete | **Delivered, with gaps listed (Z9).** `reports/releases/release-manifest.json` (after the erratum: sha256 `b8cfc45afe60db3c…`, valid JSON), from records only: code commit `7fb89aa58ad7…`, final test counts (2,775 tests, 2,767 passed, 8 skipped, 1 ignored), image digests and the api, worker-service and loader task-definition revisions, 26 approved plans with their apply outcomes where recorded (and the refused plan 12), dataset checksums and subset rules, run IDs, the sha256 of the 8 prompt files and the prompt and schema version IDs, the model configuration, evidence checksums (including the clean-checkout log and the masked cleanup log), cleanup and costs. 7 fields have no record and are listed in `fieldsWithoutRecord` and in the final report: the final tag (it goes on the commit that holds the manifest), two image-digest gaps, two plans' apply outcomes, the two cleanup plans' sha256, the model temperature (no such setting), and the snapshot IDs of the three live enrichment APIs. | [`agent-report-documentation-engineer-b4.md`](agent-report-documentation-engineer-b4.md), [`agent-report-documentation-engineer-erratum.md`](agent-report-documentation-engineer-erratum.md) |

## 2. Deliverable index status (`docs/deliverables.md`)
- **Delivered:** D02 to D11, D13, D15 to D18, D20.
- **Partly delivered:** D01 (the repository URL, the final tag and the instructor's access are the human's steps);
  D12 (no Terraform security scan was run: Checkov, tflint and tfsec were not installed, decision T15).
- **Delivered, with gaps listed:** D14 (the release manifest exists, with 10 fields without a record; no rollback was
  executed).
- **Pending the human:** D19 (the video link; the video is being edited). All 22 demonstration items were recorded
  (the human's statement, P17-H8): items 11, 14, 15, 18 and the item 22 before-listing on 2026-11-28 on the full stack;
  items 9, 10, 12, 13, 19, 20 and 21 on 2026-11-29 before the final cleanup, none of them live (P17-H10 corrected
  the P17-H8 statement that 12, 13 and 19 were live: 9, 12, 13 and 19 were recorded from archived local files and are
  labelled ARCHIVED in the video); item 22b at 20:03 UTC on 2026-11-29 after the cleanup. The
  recording is not in the repository.

## 3. Waves (Part B)
| Wave | Agent | Result | Report |
|---|---|---|---|
| B0 | incident-responder | 3 citations fixed (Write; diff-checked) | `agent-report-incident-responder-b0.md` |
| B1-a | documentation-engineer | README.md, docs/deliverables.md | `agent-report-documentation-engineer-b1a.md` |
| B1-b | documentation-engineer | reports/final-report.md (25 sections, errata) | `-b1b.md` |
| B1-c | documentation-engineer | Part A fixes A-1 to A-11, evaluation N-2 to N-9, 30 s verdict | `-b1c.md` |
| B1-d | documentation-engineer | docs/spark-driver-collects.md (autograder A01) | `-b1d.md` |
| B2 | documentation-engineer | local replay; `check.sh` PASS | `-b2.md` |
| B1-fill | documentation-engineer | replay gaps, replay results, link check | `-b1-fill.md` |
| B3-r | code-reviewer x2 | Part A REQUEST_CHANGES, Part B APPROVE | `review-report.md` |
| B3-t | test-engineer | clean checkout PASS | `agent-report-test-engineer-b3t.md` |
| repair 1 | documentation-engineer; incident-responder | all review findings | `-repair-01.md` (both) |
| B1-final | documentation-engineer | billed totals, cleanup, D20, clean-checkout counts | `-b1-final.md` |
| B4 | documentation-engineer | release manifest (10 fields without a record listed); link check 1,385 links, 0 broken | `-b4.md` |
| B3-r2 | code-reviewer x2 | re-review: REQUEST_CHANGES (3 MAJOR, 4 MINOR, 11 NIT) | `review-report-2.md` |
| (human) | the human | masked 22 lines of `logs/cleanup-final.log` (P17-H9) | `orchestrator-notes.md` |
| erratum | documentation-engineer | all 18 re-review findings and P17-H8 (P17-H9); manifest 7 gaps; link check 1,411 links, 0 broken | `-erratum.md` |
| B3-r3 | code-reviewer | final check of the erratum: **APPROVE** (1 MINOR, 5 NIT, none blocking) | `review-report-3.md` |
| P17-H10 erratum | documentation-engineer | demonstration recording labels: 9, 12, 13 and 19 ARCHIVED, 10 and 20 not live (fixes B3-r3 NIT 4), in demo-script, final report and deliverables, then README.md:23 in a follow-up; link checks 607 and 169 links, 0 broken; no reviewer check | `-erratum-2.md` |

## Factory counts
Phase 16's Y8 asked for the factory counts of phases 16 and 17 at the Phase 17 gate. These are the orchestrator's
counts from the records named, not outputs of the frozen Phase 16 scripts (`experiments/evaluation/`), which were
not rerun (no experiment-engineer wave in this phase). Each is a plain count, with its source.

| Count | Phase 16 | Phase 17 (Part A + Part B) | Source |
|---|---|---|---|
| Subagent runs | 14 (W1-0 and W1-A to W1-F: 7; W1b test-engineer; Wave 2; two Wave 3 reviewers; Wave 4; the re-review; the erratum) | Part A 2 (A1, A2); Part B 19 (documentation-engineer 11, incident-responder 2, code-reviewer 5, test-engineer 1) | phase-16 `final-report.md` section 1; this report section 3 |
| Review verdicts | REQUEST_CHANGES (3 MAJOR) then APPROVE (1 MINOR, 8 NIT) | Part A review APPROVE (4 minor, 7 nit); B3-r REQUEST_CHANGES (Part A 2 MAJOR, 6 MINOR, 10 NIT; Part B APPROVE, 6 minor, 6 nit); B3-r2 REQUEST_CHANGES (3 MAJOR, 4 MINOR, 11 NIT); B3-r3 APPROVE (1 MINOR, 5 NIT) | `review-report*.md` of each phase |
| Repair rounds recorded at the gate | 1 (Wave 4), plus the gate erratum H-21 outside the count | 1 (repair round 1), plus the human-authorized errata P17-H9 and P17-H10 outside the count | each phase's gate and notes |
| BLOCKED-ON reports | 2 (W1-E; test-engineer's interim hand-back) | 0 | the agent reports |
| Guard blocks reported (lower bound: counted from the reports' own lists) | orchestrator 7 (with the pre-commit X1), agents 24 | Part A: orchestrator 2, agents 3. Part B: orchestrator 7 (P2, K1, M1, X1 x3, W4); agents at least 19 (B1-a 3, B1-b 2, B1-d 1, B2 at least 5 classes, B1-fill 3, repair-01 1, B1-final 1, B3-t 1, B3-r2 Part B 1 (K3 on a Glob), the P17-H10 erratum 1 (X1)); B4 and the P17-H9 erratum 0 | `orchestrator-notes.md` (both parts); the agent reports |
| Disclosed rule slips | 2 (a `python3` heredoc edit; a classifier-denied heredoc) | Part A 1 (a blocked `sed -i`); Part B 2 (B2 reissued blocked read-only commands through helper scripts under `/tmp`; B1-fill's blocked heredoc write of README.md, nothing written) | the agent reports and orchestrator notes |
| Human manual interventions (disclosed) | 3 (H-8 scan, H-9 archive copy, H-23 log copy) | see section 4 | each phase's gate |
| Orchestrator errors corrected | C-7, H-16 (two wrong details told to the human) | 6: the P17-H10 work order called README.md free of the live claim (the grep matched README.md:23, but only 160 characters were read; fixed in a follow-up); Part A note item 3 (the 30 s conflict, missed the K6 override); reconciliation difference 9 (missed K28); a message routed to the wrong agent (B1-c instead of B1-a); a first link-target check resolved from the wrong folder; the cleanup-log scan that looked only for whole 12-digit words and missed a partial account number in shortened Terraform IDs (found by B3-r2, masked by the human before any commit) | `orchestrator-notes.md` |

## 4. Manual edits and interventions (Phase 17)
Done by the human: the Part A worktree and merge (Z13); the `git archive` copy for the clean checkout (P17-H1); the
copies of the replay logs, the link-check log, the cleanup logs and inventories into `logs/` (P17-H2, P17-H7); the
evidence archive `evidence/p17-final/` before the cleanup; the cleanup rehearsal and the final cleanup; the
post-cleanup read-only check; the billed-total readings ([`billed-totals.md`](billed-totals.md)); the copy of the
clean-checkout log; the in-place masking of 22 shortened-ID lines of `logs/cleanup-final.log` with `<account-id>`
(P17-H9, a disclosed redaction of evidence; line count unchanged; re-scanned by the orchestrator). Decisions given by
the human: the name (P17-H3), the Phase 15 summary errata (P17-H4), the deadline record (P17-H5), the schedule
(P17-H6), the demonstration recording dates (P17-H8), the erratum and the final check (P17-H9), the correction of
the recording labels (P17-H10).
Orchestrator redactions in this folder, each disclosed in place: the reviewer name in `agent-report-documentation-engineer-b1a.md`;
the fake key prefixes in `orchestrator-notes.md` and `review-report.md`; the partial account digits quoted in
`review-report-2.md`.
Done by the human at B4 (Z12), recorded in `orchestrator-notes.md` "B4": the university email (Z3, typed by the
human), the repository URL, the final tag name `v1.0`, the instructor-access entry, the Part A report's plain `RISKS:`
line (`agent-report-documentation-engineer-a1.md:43`, autograder E01), and the README heading `## Reproducing the
agentic workflow` with its contents link (autograder W02; Phase 17 had renamed it, and none of the three Part B
reviews caught it). Still to come: the video link, the commit, the tag, the push and `commit.txt`.

## 5. Remaining risks for the gate
- **Baseline items stated, not claimed:** both AWS pipeline runs used the `dblp-only` profile (the enrichment
  datasets are only in the local tier-main run); "at least three independently deployable runtime services": two ECS
  services and two one-off task definitions ran; the human's judgment at the gate is **partly met** (final report
  section 13 leaves it to the human).
- **A10 NOT MET on the strict basis:** $51.82 (AWS before credits $50.87 + Anthropic $0.95 + Voyage $0.00) against the
  $25 ceiling; project-only about $19.85, an exclusion the instructor has not agreed to. Billing lags about a day; the
  November invoice is final in December.
- **The cleanup's change apply** reported 11 changed against 16 planned; not confirmed that the other 5 were no-ops.
- **Known limits carried, not fixed** (no code, test, script or Terraform change in this phase): README section 9 and
  `docs/evaluation.md` 10.11; the five-plus-one Spark collect limits; the 60000 ms `syncTimeoutMs` default; graceful
  shutdown; the services README drift; the guard's false blocks met in this phase (for factory-engineer).
- **Home paths in logs:** five Phase 17 replay logs hold `/home/<user>/` (sbt build paths), the class accepted at the
  Phase 16 gate.
- **The masking gap:** `scripts/lib/common.sh` `sc_mask_registry` masks only whole 12-digit runs, so Terraform's
  shortened IDs kept a partial account number in the cleanup terminal output; masked by hand in this phase, a known
  limit for infra-engineer (no script change in Phase 17). Any future archive of Terraform output needs a scan for
  shortened IDs, not only 12-digit words.
- **The demonstration recording status** rests on the human's statement (P17-H8, corrected by P17-H10); no recording
  is in the repository. The P17-H10 erratum came after the final reviewer's APPROVE and has no reviewer check.
- **Git exclude:** `.git/info/exclude` lists `docs/agent-runs/phase-17/`, so the new files of this folder need
  `git add -f`.

## 6. For the human: the commit (by explicit paths)
- Modified: `README.md`, `docs/api.md`, `docs/architecture.md`, `docs/data-lineage.md`, `docs/demo-script.md`,
  `docs/evaluation.md`, `docs/runbook.md`, `docs/service-limits.md`, `docs/threat-model.md`,
  `docs/incidents/2026-11-28-f-api-task-stop.md`, `docs/agent-runs/phase-17/orchestrator-notes.md`,
  `docs/agent-runs/phase-17/agent-report-documentation-engineer-a1.md` (the human's E01 fix; already tracked).
- New: `docs/deliverables.md`, `docs/spark-driver-collects.md`, `reports/final-report.md`,
  `reports/releases/release-manifest.json`.
- New in this folder (with `git add -f`): the agent reports (B0, B1-a to B1-d, B1-fill, B2, B3-t, repair-01 x2,
  B1-final, B4, the erratum, the P17-H10 erratum `-erratum-2.md`), `review-report.md`, `review-report-2.md`, `review-report-3.md`, `billed-totals.md`, this
  file, `logs/**` (replay/, cleanup/, the two cleanup logs, link-check.log, clean-checkout-check.log),
  `evidence/p17-final/**`, and the human's `human-gate.md` and, after the commit, `commit.txt`.
- Then the final tag on the commit that holds the manifest (Z9, Z12), and the push.
