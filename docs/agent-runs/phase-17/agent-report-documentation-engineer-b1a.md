# Agent report: documentation-engineer, wave B1-a (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
322,674; 147 tool uses; 794 s.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, wave B1-a. Rewrite README.md against the spec's README requirements. Create docs/deliverables.md (D01 to D20 plus the agent-run evidence table).
FILES CREATED:
- /home/majorandres/scholarchain/docs/deliverables.md
FILES MODIFIED:
- /home/majorandres/scholarchain/README.md
OUTPUTS (not repository deliverables): /tmp/claude-1001/-home-majorandres-scholarchain/de91c9c8-b5e1-4d15-9339-f044f946675c/scratchpad/lc.py (link checker I wrote).
COMMANDS RUN: Read-only inspection only (ls, grep, sed -n, head, tail, wc). I ran `python3 -I` on the link checker. I did not run sbt, scripts, AWS, Anthropic or Voyage calls, or any documented command. I never read ANTHROPIC_API_KEY or VOYAGE_API_KEY.
TEST RESULTS: Not run. B2 holds sbt.
VALIDATION RESULTS: Link check of the two files: 322 relative links, 318 resolve with anchors matching headings. 4 are "expected later" (`reports/releases/release-manifest.json`, README.md:28, :102, :794 and docs/deliverables.md:231). 0 broken. A grep found no `sk-ant` or `AKIA` string, no email address, no account ID and no home path in either file. I did not run the cleanup, replay or any other command (see Not replayed).
ASSUMPTIONS:
- The spec says "README requirements" at line 2978, but the spec text I read starts the list a few lines earlier; I used the bullets as printed.
- Student name: the order says to use the marker, so I used it. See RISKS 1.
- Counts of files per phase folder are from `ls` name patterns on 2026-11-29. The folders are not frozen: phase-17 grows as waves finish.
RISKS:
1. The order and orchestrator-notes say no student name is in the repository. Every `docs/agent-runs/phase-NN/human-gate.md` (00 to 05, 12) has "Reviewer: [name]". I did not copy it; the README keeps the `[HUMAN B4]` marker. The human may fill it from there.
2. Spec deadline differs from the human's (2026-11-25 23:00 CST against 2026-11-30 20:00 CST). README section 12 has a `[HUMAN B4: evidence of the deadline change]` marker.
3. Guard blocks, none worked around: G1 "system power state change" on two read-only compound commands (a `sed -n`/`grep` on `scripts/cleanup.sh` and `infra/terraform/README.md`, and a `grep`/`sed` on `scripts/check.sh` and `plan.sh`; I used the Read tool instead). P2 on `git tag`, so I could not list tags. Both are false blocks for factory-engineer.
4. I added commands that no one has run: the Terraform `-chdir` fmt/validate lines (8.1), the fixture `curl` line (8.5), the 8.4 sample block (assembled from 8.3 rows 2 to 7 and the Phase 14 records, not run as one block) and the 8.7 cleanup sequence. They are listed in README section 11, so B2 can replay them. I corrected stale README text (plan.sh options, smoke-test signer and `--self-test`, 11 to 12 EMR steps, experiment E uses the 2-repeat manifest). I changed no other command text.
5. `scripts/run-bounded-pipeline.sh --profile ...` and `experiments/runners/emr-pipeline.sh --profile` are blocked for agents by the guard rule F1 (docs/agents.md false-blocks list), so B2 can only run their `--help`.
6. Unverified items I stated as such: Phase 13 N6 cost text (the phrase was not found in `variables.tf`); K22 finding 5b (`exp-b-burst.json` no longer exists); the owner of the stale `batch.getVectors` comment; the secret-put date.
7. Nothing was checked against the final report, `docs/demo-script.md` or `docs/runbook.md` for consistency. Those are other waves' files, and I linked them.
MANUAL ACTION REQUIRED: The `[HUMAN B4]` and `[P17 FILL]` markers below. Fix the Phase 17 deadline evidence, if any exists.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: B2 replay and the link check of all documents. Then B1-fill, B3 (clean-checkout `sbt clean check`, then the final review), and the B4 manifest and human edits.

Replayed commands
- None. I only read files. One `python3 -I` run of my own link checker (result above).

Not replayed (command, evidence source)
- Every local command in README section 11 (L1 to L20): left to B2, with `[P17 FILL]`. `sbt fmt` is not replayed at all (it rewrites sources).
- Every AWS command (A1 to A12 in README section 11): documented from the human's runs. Sources: `reports/deployments/2026-11-23-course.md`, `docs/agent-runs/phase-14/human-approvals.md`, `docs/agent-runs/phase-15/human-approvals.md`, `docs/agent-runs/phase-15/runbook-window1.md`, `docs/agent-runs/phase-15/runbook-window2.md`, `docs/agent-runs/phase-14/evidence/`, `docs/agent-runs/phase-15/evidence/`, `experiments/results/phase-15/`.
- `scripts/rollback.sh` was never run (deployment report). The cleanup rehearsal and the final cleanup are Monday 2026-11-30.
- `claude`, `/agents` and similar: an agent cannot start Claude Code.
- `regenerate.py` and the local Hadoop tier chain: not in my replay list; they need a scratch path or the raw DBLP dump.

Link check
- Two files, 322 links, 318 resolved (anchors verified), 4 expected-later, 0 broken. Checker: the scratchpad `lc.py`, not an authoritative B2 log.

Markers left
- `[P17 FILL: B2 replay]` README.md lines 143, 175, 221, 255, 263, 343, 551, 741 to 752 (the replay table rows), 759 and docs/deliverables.md:76 and :204 (and :206 in the D17 status).
- `[P17 FILL: clean-checkout test counts]` README.md:143, 743; docs/deliverables.md:76.
- `[P17 FILL: inventories before and after]` README.md:29, 665, 774, 799, 806; docs/deliverables.md:301, 302, 320 to 322.
- `[P17 FILL: cleanup rehearsal]` README.md:665, 799; docs/deliverables.md:308.
- `[P17 FILL: billed totals]` README.md:605; docs/deliverables.md:272, 294.
- `[P17 FILL: the Phase 17 logs]` docs/deliverables.md:396.
- `[HUMAN B4: student name and university email (Z3)]` README.md:3; docs/deliverables.md:396 note.
- `[HUMAN B4: demonstration video link]` README.md:27 and :562; docs/deliverables.md D19.
- `[HUMAN B4: repository URL]` README.md:28 and D01 in docs/deliverables.md:34. D01 also carries the final tag marker and an instructor-access marker (docs/deliverables.md:35, 36).
- `[HUMAN B4: final tag name]` README.md:221 and the section 12 rows.
- `[HUMAN B4: Phase 17 accepted commit]` README.md:91 and the phase table row 17. `[HUMAN B4: Phase 17 gate and accepted commit]` docs/deliverables.md:88, 206 and the table.
- `[HUMAN B4: evidence of the deadline change...]` README.md:817.
- Line numbers are from the final files. Use `grep -n "P17 FILL\|HUMAN B4"` to confirm them.

Checklist: spec README requirement to README section
- Project title: top of the file.
- Student or team identities: top, `[HUMAN B4]` marker.
- One-paragraph problem statement: top ("Problem statement").
- Architecture summary: top, linking docs/architecture.md.
- Agentic workflow summary: top ("Agentic workflow summary"), plus sections 3 and 4.
- Required local software: section 2 "Prerequisites" and section 7 "Local executables".
- AWS prerequisites: section 7 "AWS prerequisites and the read-only profile".
- Environment variable names without values: section 7 tables and the section 8.3 table.
- Exact commands for formatting, compiling, testing, packaging: section 2 "Commands, in order".
- Exact command for the bounded local or cloud sample: section 2 "Bounded local sample" and section 8.4.
- Terraform format, validate, plan commands: section 8.1.
- Source-controlled automation commands and required environment-variable names: section 8.3 (ten scripts) and 8.8.
- Deployment and smoke-test commands: section 8.3 rows 4 and 5, and 8.4.
- API query examples: section 8.5 (links docs/api.md and the contract directory; recorded AWS answers labelled aws).
- Experiment reproduction commands: section 8.6.
- Final report and video links: key-links table at the top and section 12.
- Cleanup commands: section 8.7 (cleanup date Monday 2026-11-30, inventories marker).
- Known limitations: section 9 (J10 deferrals, Phases 14 to 16, Part A review root causes, gateway verdict, Spark collects, guard limits, the task-stop entry, optional parts not implemented).
- Deliverable index: section 12 and docs/deliverables.md.
- Submission logistics, each item: section 12 table (repository URL and tag are markers; agent definitions, constitution files, "Reproducing the agentic workflow", agent-run files, video, deployed application "not available", final report, experiment results, cleanup date and inventory, deviations with the deadline note).
- Z5 "Reproducing the agentic workflow": section 4 (start Claude Code, validate, invoke each agent through the orchestrator, run test and review gates, compare evidence), plus section 5 (Phase 02 replay, no AWS).
- Z4 replay table: section 11.
- Security (K01/K02 and secrets model): section 10.

Other notes
- Optional parts stated as not implemented: OpenSearch, GitHub Actions, security scans of the Terraform (D12 not delivered), experiments d-c100, e 4-repeat and f-failure-recovery. A10 is recorded as NOT MET, strict basis.
- Orchestrator addendum applied. The gateway link is `docs/service-limits.md#api-gateway-30-second-integration-timeout-verdict`, and the verdict wording is refuted for the deployed configuration. The Spark entry is a short bullet linking `docs/spark-driver-collects.md#known-limits`. The same links are in D08 and D11.
```

---
Orchestrator notes (2026-11-29):
- Archived verbatim except one redaction: RISKS 1 quoted the reviewer name from the earlier gate files; it is shown
  here as `[name]`, because the name in the README is the human's decision (Z3). The orchestrator asks the human.
- Checked: README.md 817 lines, sections 1 to 12; docs/deliverables.md 397 lines; no `sk-ant`, no 12-digit number
  in either file; 43 and 20 marker lines.
- RISKS 4: the new local commands (Terraform `-chdir` fmt and validate, the fixture `curl`) were added while B2
  was already running from the earlier README text. After B2 reports, the orchestrator compares README section 11
  (L1 to L20) with B2's replayed list and routes any gap to a short replay run.
- RISKS 3: the G1 false block ("system power state change") on read-only `sed -n`/`grep` of files whose text holds
  the word "shutdown" or similar is the same class as Phase 15's G1 on "shutdown"; listed for factory-engineer.
