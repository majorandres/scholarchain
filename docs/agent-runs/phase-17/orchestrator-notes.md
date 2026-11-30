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

---

# Phase 17 Part B: orchestrator notes

Session: main checkout, 2026-11-29 from about 18:00Z (12:00 CST). HEAD `7fb89aa` (Phase 16 hash record), tree
clean at start. Part A merged as `fbf21a1` ("merge phase-17-part-a (Z13)"); the five Part A files of this folder are
tracked. Orchestrator model: Opus 5.5. The orchestrator writes only this folder.

## Human instructions at the start of Part B (pasted work order, 2026-11-29)
- Carried from Phase 16: re-review nits N-2 to N-9; the billed totals in `docs/evaluation.md` 6.2, 9.1 and 9.3 after
  the cleanup; the alternative explanation of the 50k byte differences, labelled unverified.
- The `docs/evaluation.md` 10.11 defects: listed as known limits. No script change, no `-v2` folder, no
  experiment-engineer wave.
- Carried from Phase 15: summary N1 to N4; the three incident-record citations; the A10 row from OPEN to NOT MET
  (strict basis).
- Demo: all 22 items are recorded; the LIVE segments before the toggles-off. The human adds the video link in B4; the
  README and the final report carry a clearly marked placeholder.
- Cleanup: the human runs the list-mode rehearsal, the final cleanup and the second inventory on Monday 2026-11-30
  morning, so the inventory (D20) and the billed totals are final.
- Timing: deadline Monday 2026-11-30 20:00 CST; everything ready to commit by about 14:00 CST.
- Z3: the human types the university email. No agent writes an email address. Commit nothing.

## Reconciliation (prompt.md "Reconcile first")
Read by the orchestrator: the gates, final reports and carry lists of phases 14, 15 and 16
(`human-gate.md`, `final-report.md`, `review-report-2.md` of each), the Part A record of this folder, the spec
sections "Required deliverables", "Agent-generated deliverable evidence", "Final report structure",
"Demonstration requirements", "README requirements", "Submission logistics" and "Cleanup requirements"
(spec checkout `a139f4a`), the `README.md` outline, `scripts/cleanup.sh` (header and output files) and
`scripts/archive-evidence.sh` (options). The gates of phases 00 to 13 were read in Part A. The full texts of
`README.md`, `modules/services/README.md`, `scripts/**` and `infra/terraform/README.md` are read in full by the
documentation-engineer runs of B1 and B2 and by code-reviewer in B3.

Differences between the work order and the repository (the repository wins):

1. **`experiments/results/phase-15/summary.md` is hash-pinned by Phase 16.** `experiments/results/phase-16/
   INPUTS.sha256:741` pins it (`fff6718a…`). Phase 15 N1, N3, N4 and the A10 row are in that file, which
   experiment-engineer owns. Editing it makes Phase 16's frozen input check report a difference, and there is no
   experiment-engineer wave in this phase. Orchestrator default, pending the human's answer: the file stays as
   frozen; documentation-engineer records N1, N3, N4 and the A10 status (NOT MET, strict basis) as an errata table
   in the final report and the deliverable index, citing the Phase 15 gate. N2 (two test gaps in
   `experiments/tests/`) is a test change, forbidden in this phase: a known limit.
2. **The incident record is now tracked.** At Phase 15 the record was untracked, so a full-file Write could not be
   checked by diff (phase-15 `agent-report-incident-responder-n1-citations.md`, orchestrator note). It is now in
   Git, so incident-responder (tools: Read, Grep, Glob, Write, Bash; no Edit) can rewrite it with Write and the
   orchestrator checks `git diff` shows only the intended lines. The Phase 17 known-limit entry for the task stop
   goes in root `README.md` section 9 (documentation-engineer); `modules/services/README.md` is service-engineer's
   and is not changed in this phase (Part A decision). So line 213 ("for documentation-engineer to list") stays true.
3. **Logs under `docs/agent-runs/phase-17/logs/`.** Subagents may not write under `docs/agent-runs/**` (guard), and
   `logs/` at the repository root matches no ownership row. As in Phase 16 (H-23), agents write logs under
   `/tmp/claude-1001/p17/`, and the human copies the large ones into `docs/agent-runs/phase-17/logs/` (a disclosed
   manual step). The orchestrator verifies each sha256 and scans each copy.
4. **`git archive` is blocked for agents.** It is not in the guard's allowed git subcommands. As in Phase 16 (H-9),
   the human creates the clean-checkout copy (`/tmp/claude-1001/p17-clean`) for test-engineer (Z10).
5. **The billed totals.** The evaluation placeholders say "added by the human at the gate (H-5)". The human gives
   the numbers to the orchestrator, which records them verbatim with the Cost Explorer read time in
   `billed-totals.md` in this folder; documentation-engineer writes them into the documents and cites that file.
   Cost Explorer lags about a day, and the November invoice is final only in December, so the figures are "posted
   as of" a stated time.
6. **The README is stale.** Its phase table and status paragraphs were last updated at Phase 07 (its own staleness
   notice). B1 rewrites it against the spec's README requirements.
7. **No student name is recorded in the repository.** Z3 forbids an agent-written email address only; the name is
   not known to the orchestrator and is not guessed. The README carries a marked placeholder for the name and the
   email unless the human gives the name.
8. **`reports/` holds only `deployments/`.** `reports/final-report.md` and `reports/releases/` are created in this part.
9. **Spec deadline text.** The spec's "Submission logistics" says 2026-11-25 23:00 CST. The human's deadline is
   Monday 2026-11-30 20:00 CST. No record of that change is in the repository; if it is an instructor-approved
   deviation, the human adds its evidence.

## Guard events in this session (none worked around)
- P2 on a read-only `git worktree list` (not an allowed subcommand). Rerun without it.
- K1 on a grep regex `/home/[a-z]*/[A-Za-z0-9_.-]*` (the pattern segment can match `.aws`). Rerun with fixed strings.
- M1 on a read-only `ls` of `.claude/.last-test-run` (as in Part A). Not retried in that form.
- The Grep tool is "not available in this session"; the orchestrator uses Bash `grep` (read-only).

## Part B wave plan (times CST)
Placeholder markers, used by every Part B document so the fill-in can find them:
- `[P17 FILL: …]` for facts that arrive later in this phase (billed totals, cleanup inventories, replay results,
  clean-checkout counts, release-manifest link);
- `[HUMAN B4: …]` for the human's own edits (video link, name and university email, final tag).

Sunday 2026-11-29:
- **B0, incident-responder:** the three citation fixes in `docs/incidents/2026-11-28-f-api-task-stop.md` (Write;
  diff-checked).
- **B1-a, documentation-engineer:** `README.md` and `docs/deliverables.md`.
- **B1-b, documentation-engineer:** `reports/final-report.md`.
- **B1-c, documentation-engineer:** Part A fixes A-1 to A-11, the `(Part B)` placeholders in the seven Part A
  documents, finishing `docs/runbook.md` and `docs/demo-script.md`, and `docs/evaluation.md` N-2 to N-9, the NOTE
  and the 10.11 known-limit wording.
- **B2, documentation-engineer (runs in parallel with B1; no document edits):** the local replay (Z4); logs under
  `/tmp/claude-1001/p17/replay/`. The only sbt process while it runs.
- **B3-t, test-engineer (after B2, alone):** `sbt clean check` in `/tmp/claude-1001/p17-clean` (the human's
  `git archive` of `7fb89aa`).
- **B1-fill, documentation-engineer:** replay results, clean-checkout counts and the link check into the documents.
- **B3-r, code-reviewer:** the final review (`review-report.md`), with the Monday placeholders listed as expected.
- **B4-draft, documentation-engineer (in parallel with B3-r):** `reports/releases/release-manifest.json` from the
  records, with the cleanup fields as `[P17 FILL]`.
- **Repair round** (if REQUEST_CHANGES), Sunday night or early Monday.

Monday 2026-11-30:
- **Human, by about 09:30:** `cleanup.sh --list-only` (rehearsal; it may run Sunday instead), the final cleanup,
  the archive of both inventories, the Cost Explorer billed totals.
- **B1-final, documentation-engineer:** the cost and cleanup fill-in (evaluation 6.2, 9.1, 9.3; final report;
  README; D20; release manifest).
- **B3-r2, code-reviewer:** `review-report-2.md` on the repair and the fill-in.
- **Orchestrator:** pre-commit scan, `final-report.md`, the gate draft. Target: ready by 14:00.

## Human addendum: autograder V1 1.0.8 on `7fb89aa` (3 FAIL, 11 WARN), 2026-11-29
Covered in the B1 documents; no code change:
- **E03:** the Phase 1 reports name scratchpad check scripts (`g3/audit_g3.py`, `g3/test_hooks.py`,
  `g3/test_validator.py`, `gen/adhoc.jsonl`, `gen/cmp_obs.py` and similar) that lived in the session scratchpad and
  were never committed. The final report's factory section states this and lists the paths (B1-b).
- **K01/K02:** `tests/adversarial/Q15Support.scala:77` and `docs/agent-runs/phase-09/diff-tests.patch:2579` hold a
  fake sentinel for the leak test. The README security section says it is fake and that no real key was committed
  (B1-a).
- **V01:** why `BedrockLlm.ModelPrefix` (`Llm.scala:207`) is fixed: the provider prefix; the model ID comes from
  configuration (B1-c).
- **A01:** every `.collect` in `modules/spark`: what it brings to the driver and why it is bounded; an unbounded
  one is a known limit. Written in a new `docs/spark-driver-collects.md` (B1-d), because `modules/spark/**` is
  spark-engineer's and is not changed in this phase, and `docs/architecture.md` is B1-c's file in parallel.
- **W01:** the final report is `reports/final-report.md` (Z2).
- **E01:** every Part B report has a plain `RISKS:` line. The human fixes the Part A report's line 43 at the gate.

Orchestrator key scan for K01/K02 (read-only, 2026-11-29, all 136 commits of `git rev-list --all`; only short
prefixes printed): `git log --all -p` holds the Anthropic key prefix only followed by `SENTINEL` (5), `THIS` (2) and
`SECRET` (2), and the AWS access-key prefixes only followed by `TEST` (4). (Prefix and value are not written together
in this file, so a key scanner does not match it; masked by the orchestrator on 2026-11-29.) In the tree at `7fb89aa`
these are test fixtures and
the archived diffs of them: `Q15Support.scala:77` ("…SENTINEL-q15-must-never-leak…"),
`tests/integration/LogRedactionHttpSpec.scala:32` ("…SENTINEL-log-FAKE…"),
`modules/rag/src/test/.../ReadinessSpec.scala:10` ("…THIS-VALUE-MUST-NEVER-APPEAR…"),
`modules/services/src/test/.../AuthHealthSpec.scala:517` ("…SECRET-VALUE-0001"),
`modules/rag/src/test/.../LlmSpec.scala:75` and `LlmTimeoutSpec.scala:51` (an AWS-prefixed "…TESTDUMMY" access key
and "dummy-secret-for-a-unit-test"),
and the phase-09, phase-10 and phase-11 patch and report copies. No other `sk-ant-` or `AKIA`/`ASIA` string exists
in the history. Other key formats (for example Voyage) were not scanned.

## Part B wave log
- **B0 (incident-responder):** COMPLETE. Diff checked: three hunks, 5 insertions, 4 deletions
  (`agent-report-incident-responder-b0.md`).
- **B1-d:** COMPLETE. `docs/spark-driver-collects.md`; 24 `.collect()` driver actions confirmed by grep; five Spark
  known limits (`agent-report-documentation-engineer-b1d.md`).
- **B1-b:** COMPLETE. `reports/final-report.md`, 846 lines (`agent-report-documentation-engineer-b1b.md`). Two
  baseline disclosures for the human: the AWS runs used the `dblp-only` profile; the "three independently
  deployable runtime services" baseline (section 13 wording to be checked by B3 against the two ECS services of the
  Phase 14 deploy record).
- **B1-c:** COMPLETE. The eight docs; A-1 to A-11 and N-2 to N-9 fixed; `sha256sum -c` of the Phase 16 freeze rc=0
  (rerun by the orchestrator) (`agent-report-documentation-engineer-b1c.md`).
- **Correction to Part A note item 3 (the 30 s gateway conflict):** wrong for the deployed configuration. Terraform
  overrides `syncTimeoutMs` to 25000 on the api task (`runtime_compute/main.tf:38`, `variables.tf` default 25000,
  decision K6). B1-c's verdict: REFUTED as deployed; gateway behaviour above 30 s not exercised; the 60000 default
  in `scholarchain-defaults.conf` remains a known limit.
- **Orchestrator routing slip:** the Spark known-limits message meant for B1-a was sent to B1-c's run. B1-c left
  B1-a's files alone and reported it; the message was re-sent to B1-a with the new 30 s anchor.
- **B1-a:** COMPLETE. `README.md` (817 lines, sections 1 to 12) and `docs/deliverables.md` (397 lines)
  (`agent-report-documentation-engineer-b1a.md`, archived with one disclosed redaction: the reviewer name quoted from
  earlier gate files). New local commands added while B2 ran (Terraform `-chdir` fmt and validate, a fixture
  `curl`): compared with B2's list when it reports; any gap goes to a short replay run. New false block for
  factory-engineer: G1 "system power state change" on read-only `sed -n`/`grep` commands.
- **B2:** COMPLETE, 2026-11-29 18:10Z to 18:54Z. `scripts/check.sh` RESULT PASS (every gate; 38.6 min; tree dirty
  with document edits only); hook tests 675/672/0 fail/3 open; package.sh `--allow-dirty` PASS; local smoke PASS 6
  of 6 with the packaged jar as a host process (the documented sbt form needs about 15 more settings; Docker Desktop
  on WSL cannot serve the host loopback: a kept negative result). Rule slip disclosed: some guard-blocked read-only
  commands were reissued through helper scripts under `/tmp` (`agent-report-documentation-engineer-b2.md`).
- **B1-fill:** started about 13:05 CST: the replay gap (L10, L11 literal, L13, L15, L16), the B2 results into the
  documents, the local-smoke text, the Phase 17 process record in the final report, a consistency pass and the link
  check of all documents. The clean-checkout markers stay for B3-t.
- **Note for the commit:** new files in this folder do not show in `git status`, because `.git/info/exclude` lists
  `docs/agent-runs/phase-17/` (Part A note, item 4). They need `git add -f`, or the exclude line removed first.
- An unrelated container (`stem-planner-db-1`) is running in the local Docker; not this project's.
- **B1-fill:** COMPLETE (`agent-report-documentation-engineer-b1-fill.md`). L10, L11, L13 and L16 replayed (exit 0);
  L15 `--check-only` refused on the dirty tree (kept as the result); link check of 13 files: 1,257 links, 0 broken,
  67 expected later (all under `docs/agent-runs/phase-17/logs/**`). Four contradictions fixed. One blocked heredoc
  write of README.md (a slip, nothing written). `.terraform/` is ignored (`.gitignore:37`).
- **B3-r (code-reviewer x2, read-only, about 13:15 CST):** split by scope as in Phase 16. Part A: README.md,
  docs/deliverables.md, reports/final-report.md (spec coverage, claims against evidence, the section 13
  service-count wording, E03, K01/K02). Part B: the Part A documents, docs/evaluation.md, docs/spark-driver-collects.md,
  the incident diff, the 22 demonstration items, the runbook cleanup safety, and the repository-wide identity and
  secrets check. The two reports are combined into `review-report.md`.
- **B3-t (test-engineer):** waiting for the human's `git archive` copy at `/tmp/claude-1001/p17-clean`.

## Human decisions and steps, 2026-11-29 afternoon (P17-H1 to P17-H5)
- **P17-H1 (clean copy, as H-9):** the human created `/tmp/claude-1001/p17-clean` with `git archive 7fb89aa`. The
  orchestrator checked: build.sbt, project/ (sbt 1.13.1), modules/, tests/ present; no `.git`; no `target/`; no sbt or
  java process running. B3-t started at once.
- **P17-H2 (log copies, as H-23):** the human copied 39 files into `logs/`: `replay/` (B2's outputs without
  `appjar/` and the `.sh` helpers; B1-fill's `replay-b/` outputs merged in, without `L13-body.json`) and
  `link-check.log`. Orchestrator verification: `sha256sum -c` of the 37 hashes the agents reported: 37 OK;
  `summary.txt` and `placeholder-vars.list` (no reported hash) are byte-equal to their `/tmp` sources. Scan of the
  39 copies: 12-digit words only `000000000000` (the emulator's dummy account, `11-help-emulator-check.log:5,29`);
  no email address; no AWS key, `sk-ant-` string or private key; no `arn:aws`; `/home/` paths in five files
  (`16-package.log` 7, `summary.txt` 1, `21-service-start.log` 1, `25-check.log` 8, `25-check.plain.txt` 8), the sbt
  and command paths, the same class as the 573 earlier files accepted at the Phase 16 gate.
- **P17-H3 (name):** the README gives the student's name as "Andres Popoca" (the human's instruction). The human types
  the university email in B4 (Z3). Routed to documentation-engineer with the repair round.
- **P17-H4 (Phase 15 summary):** confirmed: `experiments/results/phase-15/summary.md` stays frozen; the corrections
  are an errata table (the final report's errata section); the original text is not edited. Difference 1 closed.
- **P17-H5 (deadline):** the instructor extended the deadline to Monday 2026-11-30 20:00 CST in a Teams announcement.
  Recorded as an instructor-announced extension; no screenshot. Difference 9 closed. Routed to documentation-engineer
  (README section 12 marker) with the repair round.

- **P17-H6 (schedule change, 13:17 CST):** everything finishes Sunday 2026-11-29. The human runs the AWS cleanup
  and the second inventory now, in parallel with B3-t, and sends the billed totals with the Cost Explorer read time in
  about an hour. B4 ready to commit by about 18:30 CST. The cleanup fields are filled from the human's inventory
  output today, not Monday. Revised plan: when both review parts, B3-t and the human's cleanup outputs are in, one
  documentation-engineer run does the repair round, P17-H3, P17-H5, the clean-checkout counts and the cleanup and
  cost fill-in; documentation-engineer writes the release manifest (B4) after it; code-reviewer re-reviews
  (`review-report-2.md`); then the orchestrator's scan, `final-report.md` and the gate draft.

- **Correction to reconciliation difference 9:** wrong. `docs/agent-runs/phase-14/decisions.md:618-622` (K28,
  2026-11-24) already records the extension as the human's relay ("the instructor extended the deadline to Mon Nov
  30, 8:00 PM CST"); also `phase-14/final-report.md:66` and `reports/deployments/2026-11-23-course.md:78`. Found by
  B3-r Part A finding 1.
- **B3-r Part A:** REQUEST_CHANGES, 2 MAJOR (deadline record; service count), 6 MINOR, 10 NIT (`review-report.md`).
- **B3-r Part B:** APPROVE, 6 minor, 6 nit. Combined: REQUEST_CHANGES. Two more fake key families found by the
  reviewer (Voyage-style sentinels in `Q15Support.scala:80` and `ReadinessSpec.scala:11`, with patch copies) and the
  public AWS SigV4 documentation example secret in `scripts/smoke-test.sh:168`; the orchestrator's key scan covered
  only `sk-ant-` and AKIA/ASIA.
- **Repair round 1 (documentation-engineer, from about 13:25 CST):** Part A 1 to 18, B-1, B-3 to B-12, P17-H3 (name in
  README, final report and deliverables), the extended security list. Then incident-responder for B-2 (citations by
  section). The clean-checkout counts, the cleanup and the billed totals go to a separate fill run.
- **Repair round 1:** COMPLETE (`agent-report-documentation-engineer-repair-01.md`); every listed finding fixed;
  Phase 16 freeze rc=0; its link check was blocked by the guard (X1 on an inline `python3 -I -c`), redone in the fill.
- **Cleanup logs (P17-H6), arrived 13:25 and 13:29 CST:** `logs/cleanup-rehearsal.log` (RESULT: PASS list only;
  INVENTORY before 189 entries) and `logs/cleanup-final.log` (INVENTORY before 189, after 39; RESULT: PASS cleanup
  finished; RETAINED the state bucket and the reports and logs buckets). Orchestrator scan of both: 0 lines with `@`
  (the budget email does not appear), 0 twelve-digit words, 0 key patterns; the full account number appears only
  masked (`<account-id>`, 632 and 747 lines). **Corrected after B3-r2 Part B finding 1:** this scan missed a partial
  account number (the first three digits on 22 lines, and the last three on 14 of them) in 22 shortened Terraform IDs
  of `cleanup-final.log`, because it
  looked only for whole 12-digit words; see "B3-r2 result" below. The inventory files (`cleanup/`) are not copied yet. Guard: X1 on a `for` loop
  over the two files (rerun as plain commands per file).
- **B-2 (incident-responder):** COMPLETE (`agent-report-incident-responder-repair-01.md`); section citations;
  diff and cited sections verified by the orchestrator.

## Final cleanup and billed totals (P17-H7, the human, 2026-11-29 afternoon)
The human's account (message, about 13:45 CST), with the orchestrator's verification:
- **Evidence archive before cleanup:** `evidence/p17-final/` by `archive-evidence.sh --phase 17 --label p17-final
  --export-dynamodb` (scholarchain-ro), RESULT: PASS; RunLedger 113 items and EvidenceBundle 787 items, both
  truncated=false, plus 3 records. Verified: `sha256sum -c` of its `evidence-manifest.sha256` (6 entries) rc=0. The
  three `records/*.json` (package, smoke, check) are leftovers of `/tmp/scholarchain-records` from 2026-11-23 at
  commit `e7930203` (Phase 14 early), not Phase 17 records; the documents must not present them as Phase 17 runs.
- **Rehearsal:** `logs/cleanup-rehearsal.log` (`--list-only`, scholarchain-ro, out-dir
  `/tmp/scholarchain-cleanup-list`): PRECHECK 0 to add, 16 to change, 0 to destroy; RESULT: PASS list only; 150
  DELETE, 13 KEEP; destroy plan 0/0/150, nothing in `module.data_lake_evidence`.
- **Final cleanup:** `logs/cleanup-final.log` (`--yes-destroy-course`, admin profile, plain shell, out-dir
  `/tmp/scholarchain-cleanup-final`, no `--delete-evidence-buckets`), RESULT: PASS; inventory 189 entries before,
  39 after (13 evidence-module resources plus 26 data sources). The change apply reported "11 changed" against 16
  planned; the human assumes the 5 bucket policies shown as "known after apply" came out identical, NOT confirmed:
  recorded as observed. The destroy reported "150 destroyed".
- **Inventories:** `logs/cleanup/inventory-before.txt` (189 lines), `inventory-after.txt` (39), `will-delete.txt`
  (150), `will-keep.txt` (13). Verified: each byte-equal (sha256) to its source in `/tmp/scholarchain-cleanup-final/`.
  The raw plan files and apply logs stay in `/tmp` and are not copied.
- **Nothing left running (D20):** `logs/cleanup/post-cleanup-check.log`, read-only counts in us-east-1 at 19:40:18Z (the log's
  first line; the human's message said 19:38; the log wins):
  zero EMR, Neptune, ECS, EC2, NAT, Elastic IPs, load balancers, VPC endpoints, ScholarChain DynamoDB tables, ECR
  repositories, secrets, vector buckets and state machines; 3 ScholarChain buckets remain (state, reports, logs). The
  account also holds resources of an unrelated project (a CDK bootstrap ECR repository and WikiVerifyStack tables),
  not in this state and not touched.
- **Scan of `logs/cleanup/` and `evidence/p17-final/`:** no 12-digit word, no email address, no key pattern, no ARN
  with an account number, no `/home/` path. The `@` characters in the JSON are schema and prompt version tags
  (`evidence-builder@1`, `voyage-4-lite@1024:float:v1`, `archive-record@1` and similar).
- **Pre-commit scan (orchestrator, 2026-11-29 about 14:05 CST):** the 13 changed or new documents (README.md,
  docs/*.md changed in this phase, the incident record, docs/deliverables.md, docs/spark-driver-collects.md,
  reports/final-report.md): no 12-digit word, no email address, no key pattern, no `/home/` path, no ARN with an account
  number. This folder outside `logs/` and `evidence/`: only the known placeholders and explained values quoted by the
  reviewers; the fake key prefixes quoted with their values in this file and in `review-report.md` were masked (each
  disclosed in place), so a key scanner (K01/K02) does not match new Phase 17 files. `/home/<user>/` paths remain in
  eight archived agent reports (the class accepted at the Phase 16 gate). Repeated after B4.
- **B1-final:** COMPLETE (`agent-report-documentation-engineer-b1-final.md`): billed totals, cleanup and D20, the
  manual-steps list, the factory-counts link; then the clean-checkout counts (sent by the orchestrator by message).
- **B3-t:** COMPLETE (`agent-report-test-engineer-b3t.md`): exit 0; 2,775 tests, 0 failed, 0 errors, 8 skipped, 1
  ignored; contract 50/1 ignored; equal to Phase 16. The log copy into `logs/clean-checkout-check.log` is the human's.
- **B4:** COMPLETE (`agent-report-documentation-engineer-b4.md`): `reports/releases/release-manifest.json`, sha256
  `9f71aafd…4bcd`, valid JSON, 10 fields without a record; link check 1,385 links, 0 broken, the only missing target
  the pending clean-checkout log copy. Orchestrator scan of the manifest: clean.
- **B3-r2 (re-review, two code-reviewer parts, started about 14:20 CST):** Part A README, deliverables, final report,
  manifest; Part B the other documents, the incident record and the identity state of this folder.
- **Billed totals:** recorded verbatim in `billed-totals.md` with the orchestrator's arithmetic check (all equal).

- **Clean-checkout log copy (the human, during B3-r2):** `logs/clean-checkout-check.log`, sha256
  `cbd3920c3809bbb9916bb2ecfddf69e1356c42f6903b74a711a6e197e0c34da4`, equal to `/tmp/claude-1001/p17-clean-check.log`
  and to test-engineer's reported value; 5,843 lines; last line `[success] Total time: 1156 s`. Scan: no email
  address, no key pattern, no `/home/` path, no 12-digit word (the 80 lines test-engineer counted are digit runs
  inside temporary directory names and decimals, not whole words). The manifest's "copy pending" note and its
  `fieldsWithoutRecord` item 2 are updated in the P17-H8 erratum run.

## P17-H8: correction of the demonstration recording status (the human, 2026-11-29, during B3-r2)
The human's correction for `docs/demo-script.md` "Recording status" (recorded as given):
- Items 9, 10, 12, 13, 19, 20 and 21 were recorded on 2026-11-29, before the final cleanup. Items 12, 13 and 19 were
  recorded live against the base stack (the tables, the vectors and the dashboard still existed); the runtime and the
  analytics were already off.
- Items 11, 14, 15, 18 and the item 22 before-listing were recorded on 2026-11-28 on the full stack.
- Item 22 also has a segment 22b, recorded at 20:03 UTC on 2026-11-29 after the cleanup: the cleanup `RESULT: PASS`
  line, the inventory line counts (189 before, 39 after), and a live read-only post-cleanup check (all counts 0 except
  the 3 kept buckets).
- The video is being edited; the human gives the link for the `[HUMAN B4: demonstration video link]` markers when it
  is uploaded.
Consequence: every statement that "all 22 items were recorded, the live ones before the toggles-off of 2026-11-28"
(demo-script, README, deliverables D19, the final report, this folder's final-report.md) is wrong for these items. The
re-review (B3-r2) was already reading those files, so the correction is applied after it returns, as a
human-authorized erratum outside the repair-round count (the Phase 16 H-21 precedent), by documentation-engineer, and
checked by the orchestrator. The human statement is the only record (no recording is in the repository).

## B3-r2 result (re-review, 2026-11-29 about 14:45 CST)
`review-report-2.md` (saved with the partial account digits redacted, disclosed). Combined **REQUEST_CHANGES**:
- Part A: 1 MAJOR (two `[P17 FILL` markers left: README.md:143 and docs/deliverables.md:420), 4 MINOR (manifest
  fields that do have records; the passed-count label 2,775 against 2,767 passed; a sixth fake Voyage-style value at
  AuthHealthSpec.scala:518 not listed; README row L7 still names contractTests as the second pass), 7 NIT.
- Part B: 2 MAJOR, 4 NIT. MAJOR 1: `logs/cleanup-final.log` holds the first and last three account digits on 22 lines
  (8083, 8105-8108, 8126, 8129, 8130, 8133, 8134, 8194, 8199, 8208, 8211, 8216-8223): Terraform's "Still destroying"
  lines shorten IDs over 80 characters in the middle, and `sc_mask_registry` (scripts/lib/common.sh) masks only whole
  12-digit runs. Confirmed by the orchestrator (22 lines, `id=…[digit]...` pattern), without printing the digits; no
  other Phase 17 log or evidence file has the pattern. Not committed. MAJOR 2: P17-H8 (the demo recording status),
  planned.
- Prior findings: Part A 1 to 18 and B-1: 16 resolved, 2 partly; B-2 to B-12: all resolved.
- The one repair round of Z10 is spent. The three MAJOR items block the commit; they go to the human for a decision.

## P17-H9: the human's decisions on B3-r2 (2026-11-29 about 14:50 CST)
- **Masking:** the human masks the 22 lines of `logs/cleanup-final.log` with `<account-id>` in place, in their own
  terminal (a disclosed manual redaction of evidence; the original stays in `/tmp`). The orchestrator re-scans the
  result for shortened IDs and records the new sha256.
- **Erratum scope:** one human-authorized erratum run (the Phase 16 H-21 precedent, outside the repair-round count)
  covering every B3-r2 finding: the three MAJOR items (P17-H8, the two markers, the masked log's hash in the manifest)
  and all MINOR and NIT findings, text-only, from records already in the repository; plus the masking gap of
  `sc_mask_registry` as a known limit (infra-engineer; no script change in Phase 17).
- **Verification:** a short read-only code-reviewer check of only the erratum changes, the masked log and the
  remaining markers, saved as `review-report-3.md`, so that the spec's final-gate item "Final reviewer returns
  APPROVE" has a verdict on the final state.
- **Masking done (the human, about 14:55 CST):** "22 SQS URL fragments replaced with `<account-id>...`, line count
  unchanged, 0 left"; new sha256 starts `ebd9824bef39`. Orchestrator re-scan: sha256 prefix equal; 8,421 lines (as
  before); 0 lines with a shortened ID (`id=…[digit]...`), 0 `amazonaws.com/` followed by a digit, 0 runs of three
  digits followed by `...`, 0 twelve-digit words; 22 `<account-id>...` fragments; lines containing `<account-id>` went
  from 747 to 769 (+22, the masked lines only). No other file of this folder has a shortened-ID pattern; none in the
  phase-14, phase-15 or phase-16 evidence either. The erratum run records the new sha256 in the manifest (its item 11).
- **Erratum:** COMPLETE (`agent-report-documentation-engineer-erratum.md`); manifest sha256 `b8cfc45afe60db3c…`,
  7 fields without a record; link check 1,411 links, 0 broken.
- **B3-r3 (final reviewer check):** **APPROVE** (`review-report-3.md`): all 18 findings and P17-H8 resolved; the
  masked log clean; 6 new non-blocking findings (1 MINOR, 5 NIT), left to the human's decision.
- **Final pre-commit scan (orchestrator, about 15:25 CST)** of the 14 deliverable files and all of this folder
  (logs and evidence included): no shortened account ID; no key prefix with a value; no `[P17 FILL` in the
  deliverables. Twelve-digit words only the known placeholders (000000000000, 111111111111, 123456789012), the RFC
  4122 example tail and the three restored Phase 16 hash fragments, all quoted in the reviewers' check-8 lists; email-
  shaped strings only the explained `noreply@anthropic.com`, `git@github.com`, `user@github.com` and the file name
  `query-planner@1.md`, in the same lists. `/home/<user>/` paths remain in archived agent reports and replay logs (the
  accepted class).
- **Guard false blocks met in Part B, for factory-engineer (no change in this phase):** P2 on `git worktree list` and
  `git tag` (listing); K1 on regexes with `.*` or `[A-Za-z0-9_.-]*` segments; M1 on an `ls` of the test marker; X1 on
  `awk` `$` fields, on `$` inside quoted regexes, on `for` loops and on `python3 -I -c`; W4 on a `$VAR` redirect target
  into the scratchpad; G1 on read-only `sed -n`/`grep` of files mentioning a shutdown; K3 on a long Glob brace pattern.

Guard events (orchestrator, not worked around): X1 on an `awk '{print substr($1,…)}'` hash listing (replaced by
`sha256sum -c` against a written list, a different method); X1 on a scan whose regexes held `$` anchors (rerun with
`$`-free patterns, the documented workaround for the false-block class "`$` inside quoted regexes").

## B4: the human's decisions and edits (2026-11-29, after 15:25 CST)
The human's message, recorded as given:
- **The six B3-r3 findings** (1 MINOR, 5 NIT): left as they are. They stay on record in `review-report-3.md` and
  are listed under the gate's Dispositions as carried, not fixed. No documentation-engineer run.
- **Three services: partly met** (the human's judgment, which the documents leave to the human). Two long-running
  ECS services (`api`, `worker-service`) and two one-off task definitions (`loader`, the embedding `worker`) ran;
  three independently deployable long-running services are not claimed.
- **The human's edits at the gate:**
  - the university email (Z3, typed by the human; no agent wrote or read back an email address);
  - the repository URL (`https://github.com/majorandres/scholarchain`), the final tag name `v1.0` and the
    instructor-access entry;
  - E01: line 43 of `agent-report-documentation-engineer-a1.md` now starts with a plain `RISKS:`;
  - W02, a new FAIL from autograder V1 1.0.8: B1-a had renamed the README heading to `## 4. Reproducing the
    agentic workflow`; the check needs the exact name. The human renamed it to `## Reproducing the agentic workflow`
    and fixed the contents link at README.md:36. None of the three Part B reviews caught it. (Phase 07's README repair
    had fixed the same exact-heading requirement, `phase-07/agent-report-documentation-engineer-readme-repair-01.md`
    item 5.)
  - the masked `logs/cleanup-final.log`: 8,421 lines, 22 masked, 0 fragments, sha256 starts `ebd9824bef39`.
- **Gate draft:** the human asked the orchestrator to draft `human-gate.md` in the Phase 16 format, with the video
  link and the Phase 17 accepted commit left as `[HUMAN B4]` markers, then to run the pre-commit scan over the
  section 6 paths, the a1 report and the draft, and stop. Nothing is committed.

Orchestrator checks of the B4 edits (read-only):
- `git diff` of the a1 report: one line changed (43), from `RISKS (defects … documents):` to `RISKS: defects …`.
- `reports/releases/release-manifest.json` unchanged: sha256 `b8cfc45afe60db3c…69fa`. `logs/cleanup-final.log`:
  sha256 `ebd9824bef39f7a0…6fa`, 8,421 lines, the same as after P17-H9.
- README: the heading is at line 237 and the contents link at :36 resolves to it. The repository URL is at
  README.md:27, :825, :845 and docs/deliverables.md:35; `v1.0` at README.md:28, :241, :825, :846,
  docs/deliverables.md:36 and reports/final-report.md:923; the instructor-access entry at docs/deliverables.md:37.
- Remaining `[HUMAN B4` markers: the video link (README.md:22, :580, :838, :851; docs/demo-script.md:19, :83, :449;
  docs/deliverables.md:329; reports/final-report.md:9) and the Phase 17 accepted commit (README.md:91;
  docs/deliverables.md:77, :423), plus the two legend lines that describe the markers (docs/deliverables.md:18,
  reports/final-report.md:33).
- **For the human, found in this check (documentation-engineer's files; the orchestrator does not edit them):**
  1. The W02 rename left one link on the old anchor: docs/deliverables.md:57 links to
     `../README.md#4-reproducing-the-agentic-workflow`, which no longer exists. Every other README anchor used in
     README.md, docs/ and reports/ resolves to a heading. The earlier link checks did not test anchors.
  2. docs/deliverables.md:37 now says the instructor access is "public from submission (instructor's submission
     rule)". The specification says "Private GitHub repository" (spec README.md:431, D01 at :2765), "URL of the
     private repository" (:3010) and that students must not share "Their private repository" (:2935). No record of a
     public-at-submission rule was found under `docs/agent-runs/` at this check. Resolved by the human: the source is
     the instructor's Teams post of 2026-11-19, recorded in `human-gate.md` (the B4 visibility decision and the
     Instructor conditions line), with the human's full-history scan of 2026-11-29.
- Guard: X1 on an `awk -F:` line filter of the spec's headings (known class); the spec lines were read with the Read
  tool instead.

B4 pre-commit scan (orchestrator, read-only) of the `final-report.md` section 6 paths (the 15 files outside this
folder and all of this folder, logs and evidence included, so the a1 report too), then of `human-gate.md` and the two
files edited after the scan (this file and `final-report.md`):
- no key value (Anthropic, AWS access-key, GitHub or Voyage-style patterns, private-key blocks); no
  `ANTHROPIC_API_KEY=` or `VOYAGE_API_KEY=` with a value;
- no ARN with an account number, no `amazonaws.com/` followed by a digit, no `id=…[digit]...` shortened ID. The runs
  of three digits followed by `...` are a decimal (`b3t.md:48`), abbreviated hashes (`data-lineage.md:272`, `:343`,
  `review-report.md:46`), a year in an evidence snippet and a truncated DBLP homonym number (`EvidenceBundle.json`);
- 12-digit words: only `000000000000` (7), `111111111111` (2), `123456789012` (2), the RFC 4122 tail (1) and the
  three restored Phase 16 hash fragments (1 each), as at the 15:25 scan;
- email addresses: the human's university email at README.md:3, reports/final-report.md:3 and
  docs/deliverables.md:434 (the human's B4 edits; not reproduced here); the other email-shaped strings are the
  explained `git@github.com`, `noreply@anthropic.com`, `user@github.com`, the MCP package names `…@1.6.0`,
  `…@1.0.18`, `…@1.2.4` and the file name `query-planner@1.md`;
- no `[P17 FILL` outside this folder;
- `/home/<user>/` paths: 73 lines in 15 files (10 archived agent and review reports, 5 replay logs), the accepted
  class; none in `human-gate.md`, this file or `final-report.md`.
- `human-gate.md` (draft for the human's review): 203 lines, sha256 `9cf50af095cd0692…`; two marker kinds left as the
  human asked (the video link; the Phase 17 accepted commit). Nothing committed; the orchestrator stops here.

## P17-H10: correction of P17-H8, the live recordings (the human, 2026-11-29, while assembling the video)
The human's correction, recorded as given:
- The human checked the recordings of items 9, 12, 13 and 19 (2026-11-29, 03:53 to 04:05 UTC, before the cleanup).
  None is a live AWS read; each runs jq, column or grep on archived local files:
  - 9: `$D/emr-steps.csv` and the Hadoop README job graph;
  - 12: `$E/p15-w2/dynamodb/RunLedger.json` and `EvidenceBundle.json`;
  - 13: the saved smoke-run bundle `$E/p15-w2/experiments/smoke-after-start-extra/bundle-parsed-8.json`;
  - 19: the dashboard definition in `infra/terraform/modules/observability/main.tf` and `$E/p15-w2/cloudwatch/metrics.json`.
- The P17-H8 statement that 12, 13 and 19 were recorded live against the base stack was wrong. The live recordings
  are items 11, 14, 15, 18 and the item 22 before-listing (2026-11-28), plus segment 22b after the cleanup. The video
  now labels 9, 12, 13 and 19 as ARCHIVED.
- Decision: a narrow, text-only erratum (P17-H10), outside the repair-round count (the Phase 16 H-21 precedent), of
  every place that calls these items live: at least docs/demo-script.md lines 78, 99, 100, 106, 188, 251, 338 and 434
  to 436, reports/final-report.md:43, docs/deliverables.md:333, and in the gate P17-H8 and disposition NIT 4. Record it
  in the gate, re-scan the changed files, and stop.

Orchestrator checks before routing (read-only):
- `$E` matches `docs/agent-runs/phase-15/evidence/`: `p15-w2/dynamodb/RunLedger.json`, `EvidenceBundle.json` and
  `p15-w2/cloudwatch/metrics.json` are tracked there. `bundle-parsed-8.json` is **not** in the repository: that
  folder holds `bundle-parsed-A.json` and `bundle-parsed-B.json`. `$D` is not stated; the repository holds two
  `emr-steps.csv` (`experiments/results/phase-15/derived/` and `experiments/results/phase-16/5-performance/`). The
  documents name these files without choosing a path the human did not give.
- More places than the human's list carry the same claim: docs/demo-script.md:10-12 (the recording status), :75-76
  (blocks B and C of the recording order), :96 (item 9's label), :205 and :209 (item 10, "Show (LIVE, recorded)"),
  :238-239 (item 12) and :363-364 (item 20, review-report-3 NIT 4). Items 10 and 20 are not in the corrected list of
  live recordings either. README.md, the release manifest and docs/evaluation.md carry no such claim.
- sha256 before the erratum: docs/demo-script.md `84451a52…53`, reports/final-report.md `8a4da096…37`,
  docs/deliverables.md `2b428d4b…1b`.

P17-H10 erratum: COMPLETE (`agent-report-documentation-engineer-erratum-2.md`, archived with the human's email
address redacted twice, disclosed in place). Orchestrator check: the before-copies match the hashes above; `diff`
shows changes only in the reported regions (demo-script 16 hunks, final report 1, deliverables 1); README.md,
docs/evaluation.md and the manifest unchanged; the three files scanned clean (no 12-digit word, key, ARN with an
account number, shortened ID or `/home/` path; email only the human's own at reports/final-report.md:3 and
docs/deliverables.md:436). Agent guard event: one X1 on a loop, not worked around. No code-reviewer check (not in
the human's order). Recorded in `human-gate.md` (P17-H8, P17-H10, the reviews, final-gate item 6, NIT 4 fixed, the
moved line numbers) and in this folder's `final-report.md` (D19 status, waves, factory counts, commit list). This
folder's `final-report.md` had repeated the wrong P17-H8 claim (section 2); corrected there too.

**Orchestrator error, corrected:** the routing check above says "README.md … carry no such claim". Wrong: README.md:23
has it. The grep for "base stack" had matched README.md:23, but the orchestrator read only the first 160 characters of
that line. The final re-scan found it. The same documentation-engineer run was resumed with a follow-up for that
line only (before-copy `0996d7fa…2f05` verified; one line changed; README.md sha256 now `ac9a066ec5d44840…d857`;
scan clean; link check 169 links, 0 broken). Recorded in the archived report, the gate and this folder's
`final-report.md`.
