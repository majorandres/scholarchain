# Phase 17 Part A: orchestrator notes

Session: the Part A worktree session (Z13), `~/scholarchain-p17a`, branch `phase-17-part-a`,
2026-11-23. Orchestrator model: Opus 5.5. The session writes only `docs/agent-runs/phase-17/`;
documentation-engineer writes the Part A documents of Z1.

## Reconciliation (prompt.md "Reconcile first")
Read: the `human-gate.md` of phases 00 to 13, `instructor-approval-2026-11-19.md`,
`docs/agents.md`, and, for the configuration values below, `infra/terraform/**` and
`modules/core/src/main/resources/scholarchain-defaults.conf`. `README.md`,
`modules/services/README.md`, its contract examples, `scripts/` and `infra/terraform/README.md`
are read in full by documentation-engineer in A1 and by code-reviewer in A2.

Differences between the work order and the repository (the repository wins):

1. **Worktree HEAD.** Z13 says the worktree starts "from that commit" (the Phase 13 gate commit).
   HEAD is `b29c6ef` ("phase-13 human: approvedCommit in the experiment manifests"), one human
   commit after the recorded gate commit chain (`a35a919` accepted, `c91a68e` hash record). It
   changes only `experiments/**` manifests, which no Part A document depends on except as a
   pointer. Part A documents cite file paths, not commit hashes, except where a gate is cited.
2. **The `aws-docs` MCP server and decision 3.** Z1 says the service-limit values "come from the
   `aws-docs` MCP server". Decision 3 gives MCP tools to the main thread only; no agent has them.
   The orchestrator therefore made the lookups itself on 2026-11-23 and recorded them verbatim in
   `service-limits-sources.md` in this folder. documentation-engineer writes
   `docs/service-limits.md` from that file only, and marks anything else "not verified".
3. **API Gateway integration timeout (a defect, not fixed in this phase).** The HTTP API's
   maximum integration timeout is 30 seconds and cannot be increased
   (`http-api-quotas.html`, read 2026-11-23). `infra/terraform/modules/runtime_compute/main.tf`
   sets no `timeout_milliseconds` on the VPC-link integration, and the service's
   `services.query.syncTimeoutMs` is 60000. So a `sync` query that runs longer than 30 seconds
   behind API Gateway ends at the gateway, and the client never sees the service's 202 job
   reference, although the job keeps running in the service. Phase 9 measured `ask` at 15 to 34 s
   per question, so this is reachable. Under the phase rules ("No change to code, tests,
   prompts, Terraform, scripts"), it goes to the human and is a known limit in
   `docs/service-limits.md` and `docs/api.md`. Owners if the human routes a fix: service-engineer
   (`modules/services/**`) or domain-engineer (the default in `modules/core/**`) for
   `syncTimeoutMs`; infra-engineer for the integration timeout. Phase 14 should use `async` or
   short questions through the gateway until then. Not yet observed on AWS: **(Part B)** confirms
   or refutes it from the Phase 14 smoke records.
4. **Phase 13 J10 deferrals.** The README section 8 drift (review-2 N3, finding 16) and the cost
   text difference (N6) were deferred to Phase 17. `README.md` is a Part B document (Z2), so both
   stay for B1. Part A does not edit `README.md`.
5. **No run outputs in the worktree.** The worktree is a fresh checkout: no `target/` folders and
   no `datasets/raw/`. The data-lineage trace therefore uses only committed evidence (archived
   results under `docs/agent-runs/**`, committed fixtures and test resources). Each ID in it is
   labelled with its source (fixture, local run, or (Part B) for AWS).
6. **`reports/` does not exist yet.** It is created in Part B (final report, release manifest).

## Guard events in this session
- **M1, false block on a read-only command.** The orchestrator's survey `ls` included
  `ls -la .claude/.last-test-run`; the guard blocked the whole command as M1
  (protected-generated-file), as in P3-13. Not retried in that form. The survey was rerun without
  the marker path. So the orchestrator did **not** check that the human created the marker in
  this worktree (Z13). No `sbt` runs here, and the A1 paths (`docs/**`) are not checked by the
  test hook, so the marker is not needed for Part A.
- **K3, read root keyed to the main checkout.** A large tool output was saved under
  `~/.claude/projects/-home-majorandres-scholarchain-p17a/<session>/tool-results/`. The guard's
  K3 read root names only `~/.claude/projects/-home-majorandres-scholarchain/<session>/tool-results/`
  (the main checkout's project folder), so the Read was blocked. Not worked around: the same repo
  files were read again in smaller pieces. This is a **worktree limit of the guard** for the
  human's notice (factory-engineer owns the read-root list; a change is constitutional).

## Wave A1 (documentation-engineer)
- Report saved verbatim as `agent-report-documentation-engineer-a1.md`.
- The orchestrator checked `git status --short` after the wave: only the seven Z1 files are new
  (`docs/api.md`, `docs/architecture.md`, `docs/data-lineage.md`, `docs/demo-script.md`,
  `docs/runbook.md`, `docs/service-limits.md`, `docs/threat-model.md`); nothing modified.
- **Report-format deviation.** The work order's rule asks for full repo-relative paths in
  `FILES CREATED`; the report gives absolute worktree paths. The paths are complete and
  unambiguous; recorded, not re-run.
- **Process deviations the agent reported itself:** one attempted `sed -i` on its own file
  (blocked by W4, then done with Edit; nothing changed by the shell); `python3 -I -c` reads of
  JSON; two other false blocks (K2 on `s.get('env')`, X1 on a loop variable). It also reports
  that its Read and Grep tools were "not available" and that it used Bash `grep` instead. The
  orchestrator has not verified the cause. It may be the same worktree read-root issue as K3
  above; it is listed for factory-engineer with the K3 observation.
- **New defects for the human** (agent RISKS 2 to 7; not fixed in this phase; stated as known
  limits in the documents): smoke-test `--aws` check 3 and experiment D both use sync queries
  through the gateway (item 3 above); the CloudWatch dashboard has no EMR-node or ECS-task widget
  and its `ScholarChain` application widgets have no publisher; a stale "unverified (G7)" comment
  on `batch.getVectors`; the Idempotency-Key error message omits `-`; the
  `query-sync-evidence-not-persisted` contract example shows `"answer": null` against the code;
  `modules/services/README.md` drift (job links, 202 body, "Phase 13 items").

## Wave A2 (code-reviewer)
- Verdict saved verbatim as `review-report-a.md`: `VERDICT: APPROVE`, 0 major, 4 minor (A-1 to
  A-4), 7 nit (A-5 to A-11). All findings are documentation-engineer's and are carried to wave B1
  (prompt.md: "Findings are fixed in Part B"). Root causes outside the documents (A-5 N8, A-11,
  and an `execute-api:Invoke` grant for `scholarchain-ro` if the human wants agent diagnosis
  through the gateway, A-2) are infra-engineer's and need a human decision.
- **Safety-relevant for Phase 14 (main checkout), before Part B:** A-3. The runbook draft tells
  the human to delete an ER output prefix before a rerun with a new `--run-label`, which the
  scripts show is unnecessary and destroys diagnosis evidence. The draft is not used by Phases
  14 to 16 (they follow `infra/terraform/README.md`), but the human should not follow that runbook
  line until B1 fixes it.
- The reviewer used Read, Grep and Glob without any block in this worktree, so the A1 agent's
  report that those tools were "not available" is not explained by the K3 read root alone.
  Recorded as unverified.
- The reviewer sampled; it did not check the course specification's 22 demonstration items.
  B3's final review should.

## Carried to Part B (B1, documentation-engineer)
- Review findings A-1 to A-11 (`review-report-a.md`).
- Every `(Part B)` placeholder in the seven documents.
- Replace the A1 status lines (Part A draft, `b29c6ef`) with the Part B commit, and finish
  `docs/runbook.md` and `docs/demo-script.md` (Z2).
- The README items from Phase 13 J10 (section 8 drift, cost text) and the
  `modules/services/README.md` drift that `docs/api.md` section 12 lists (the services README
  itself is service-engineer's; this phase does not change it, so B1 only states it).
- Confirm or refute the 30-second gateway conflict from the Phase 14 smoke and experiment D
  records, and update `docs/service-limits.md` and `docs/api.md`.

## For the human now (not routed by this session)
1. The API Gateway 30-second integration timeout against `syncTimeoutMs = 60000` (item 3 above),
   which affects the Phase 14 smoke check 3 and experiment D. Decide before those runs whether to
   use `async`, accept gateway cuts as a measured result, or route a fix (infra-engineer,
   service-engineer or domain-engineer). Any fix is a code or Terraform change outside Phase 17.
2. The A1 defects listed under "Wave A1" (dashboard, stale comment, Idempotency-Key message,
   contract example, services README drift): route or accept as known limits.
3. The worktree guard observations (M1 marker reference, K3 read root, the A1 tool
   availability report): for factory-engineer if a change is wanted (constitutional).
4. Merge per Z13: commit the Part A files in the worktree by explicit paths, move the main
   checkout's untracked `docs/agent-runs/phase-17/prompt.md` aside, merge `phase-17-part-a` with
   `--no-ff`, remove the worktree. **Difference from Z13 found at the end of A2:**
   `docs/agent-runs/phase-17/` is ignored through the shared `.git/info/exclude` (line 21, in the
   main repository's `.git`, which every worktree shares), and `prompt.md` is **not** tracked on
   this branch (`git ls-files docs/agent-runs/phase-17/` is empty). So `git status` shows only the
   seven `docs/*.md` files, and the five files in this folder (`prompt.md`,
   `orchestrator-notes.md`, `service-limits-sources.md`,
   `agent-report-documentation-engineer-a1.md`, `review-report-a.md`) are staged only if the
   human removes that exclude line or adds them by explicit path with `git add -f`. Once
   `prompt.md` is committed on the branch, the move-aside step in the main checkout is needed as
   Z13 says.

## MCP servers in this session
- `aws-docs`: connected; used for `service-limits-sources.md` only.
- `aws-api`: failed to connect (CONNECTION_CLOSED). Not needed (V-H15: no phase uses it).
- `github`: failed to connect ("Authorization header is badly formatted"). Not needed.
