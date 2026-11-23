# Phase 13 — human decisions

Recorded by the orchestrator from the human's messages in the Phase 13 session. The orchestrator's
reasoning and evidence are in `orchestrator-notes.md`.

## During wave 2 (2026-11-23, about 02:30)
- **H1. Embedding workers: restore Terraform only, with conditions.**
  - infra-engineer restores the worker ECS service on `embedding-work` as Phase 12 accepted it:
    desired 0, min 0, max 2, SQS backlog target tracking.
  - The run-task embedding job stays the way real embedding runs.
  - A scaled-out task adds no vectors beyond the bounded run and makes no unbounded Voyage calls.
  - The README states the known gap: no module consumes the queue, so Phase 15 experiment C is a
    scaling-policy test (seed, scale out, purge, scale in), and drain time is not measured.
  - No Scala change and no extra sbt runs.
- **H2. The EMR pipeline gap is fixed within Phase 13**, because it blocks Phase 14 AP7, the small
  real-DBLP run (instructor condition A1).
  - build-engineer: the ER assembly is a `build.sbt` change only, with nothing under
    `modules/entity-resolution/**` (A8).
  - infra-engineer: EMR stage arguments and wrappers under `scripts/`, one step per job, with the
    snapshot or slice as a parameter. The ER wrapper copies its inputs from S3 and its outputs back.
    Timeouts on every AWS call. No agent runs them.
  - The final report lists the Phase 14 AP7 command sequence.

## At the wave-4 stop (2026-11-23, after the human's `plan.sh` runs)
Plans: `p13-off` 160/0/0, sha256 `5c6b8a09…`; `p13-on` 194/0/0, sha256 `264e6012…`. Both PASS, with no
replacements or destroys. The orchestrator recomputed both checksums from
`/tmp/claude-1001/phase-13-plans/`, and they match. The lines are in `logs/human-plans.txt`.
- **J1. Entity-resolution heap: an m5.xlarge primary node for the AP7 run, keeping the slice size.**
  The primary instance type is a variable in `modules/emr` (`master_instance_type`) but is not exposed
  at the root, so infra-engineer exposes it in the repair round with the default unchanged. The human
  reruns both plans after the repair. The final report's AP7 command sequence carries the override.
- **J2. Worker hold confirmed.** `worker-service` tasks hold for 30 minutes, then exit. They add no
  vectors and make no Voyage calls.
- **J3. U4 reading accepted:**
  - refuse a plan file newer than its record, and a record older than 12 hours;
  - `--no-push` is the two-step deploy;
  - `--smoke-health-only` is never used for the Phase 14 deploy, which runs the full smoke test.
- **J4. factory-engineer's guard-message edit is kept** (message text only; rule and exit code
  unchanged).
  - The auto-mode backstop is recorded as a known limit.
  - No settings change this phase.
  - The human ratifies the factory diff at the gate.
- **J5. Deferrals accepted.** Both are listed in the final report:
  - the G5 TTL rule, which conflicts with services test M1d;
  - spark-engineer's tier-3 `.collect` comments and the N3 README wording.

  Phase 14 AP8 still checks that no stale vectors are excluded.
- **J6. R4 accepted as a known limit.** Past 10,000 name matches, the answer abstains as
  RESEARCHER_NOT_FOUND. The README limits section must say so, and the reviewer still checks it.
- **J7. Wave 5 approved.**

## At the review (wave 5, REQUEST_CHANGES)
- **J8. J3 amended for AP7 (review finding 5).** The human chose "Allow health-only at step 6":
  - Step 6 of the AP7 sequence, the runtime-on deploy, uses `--smoke-health-only`, because no data
    exists before the loader runs in step 7.
  - Step 8 runs the full `smoke-test.sh --aws` after the load, and that is the Phase 14 smoke gate.

## At the gate (2026-11-23, after `review-report-2.md` APPROVE)
Recorded by the human.
- **J9. factory-engineer's diff is ratified** (`diff-factory.patch`): known limits 10 to 15 (15 is the
  auto-mode backstop, J4), the `/rollback` writers, the F1 `--profile dblp-only` false block, the
  aws-api retirement, HK2-L20 and the live guard-message text. The Phase 13 session ends at this
  gate, so the ratified files are in effect from the Phase 14 session on.
- **J10. The README text drift is deferred to Phase 17:** review-2 N3 and finding 16 (section 8 lacks
  `--emr-primary-type` and `--require-clean`; two stale sentences) and N6 (the EMR cost text). Phase 17
  rewrites the README and replays its commands (Z5), so a fix now would be redone there.
- **J11. A clean tree with unrun phase folders.** `plan.sh --require-clean`, `deploy.sh` and the
  pipeline refuse any untracked path, and `docs/agent-runs/phase-14` to `phase-17` must not be
  committed before their phase runs. The human lists those four folders in `.git/info/exclude`, which
  is local and never committed. Each phase's line is removed right before that phase's commit.
- **J12. `approvedCommit`** in the six manifests is the Phase 13 accepted commit (`commit.txt`), set by
  the human with `experiments/scripts/set-approved-commit.sh` after the hash commit and committed on
  its own. `run-experiment.sh --check-only` is then run on each manifest.
- **J13. Carried to Phase 14** (`final-report.md` sections 5 and 6): N1 before any reload on a
  recreated Neptune cluster; N8, export the admin profile for AP7 steps 3, 7 and 8; N2, keep AWS CLI
  error lines out of recordings; findings 12, 13, 14 and 17 stay recorded, with no IAM change unless a
  later review asks for one.
- **J14. Old plan files are deleted.** `/tmp/claude-1001/phase-13-plans/` holds plan files with the
  account ID and the budget email. The human deletes it after the commit; the summary lines and
  checksums stay in `logs/human-plans.txt`. Deployable plans are made in Phase 14 with
  `--require-clean`.
