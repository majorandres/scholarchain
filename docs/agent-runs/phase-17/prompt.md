# Phase 17 — Documentation, final review and release

Work order: the course specification's Phase 17 text (README.md "Phase 17"), quoted verbatim below. It is followed by the ScholarChain decisions Z1 to Z12, which refine the spec text and take precedence where the two differ.

Phase 17 runs in two parts. **Part A** writes the documents that depend only on accepted code and scripts, and can start after the Phase 13 gate. **Part B** writes the documents that need the Phase 14 to 16 results, then runs the final review, the final test run and the release manifest. The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`, A1 to A11) applies.

```text
Use the documentation-engineer agent to create the complete ScholarChain documentation from verified repository state and archived experiment evidence.

Required documentation:
- README.md with student name, university email, project summary, architecture, prerequisites, exact build commands, exact local test commands, exact Terraform plan commands, deployment path, bounded data-run path, query examples, cleanup path, and known limitations.
- docs/architecture.md with build-time and runtime diagrams.
- docs/agents.md already owned by factory-engineer and referenced, not rewritten.
- docs/data-lineage.md tracing source dataset to Hadoop output, Spark output, stores, evidence, and answer.
- docs/threat-model.md covering prompt injection, data poisoning, credential exposure, over-permission, denial of service, destructive commands, and provenance tampering.
- docs/service-limits.md recording the current verified limits and Region availability used by the implementation.
- docs/runbook.md covering deployment, smoke tests, common failures, rollback, incident escalation, and cleanup.
- docs/evaluation.md with methods, raw-result pointers, tables, plots, uncertainty, and threats to validity.
- reports/final-report.md with problem, motivation, architecture, implementation, agentic workflow, experiments, results, costs, failures, lessons, and limitations.
- docs/demo-script.md for the final demonstration.
- An API specification or route reference.
- A complete deliverable index.

Rules:
- Replay commands before documenting them.
- Do not invent successful results.
- Link every result table to raw or derived evidence.
- State when an optional component was not implemented.
- Do not edit docs/agents.md or constitutional artifacts; route corrections to factory-engineer.

After documentation, use code-reviewer for a final read-only repository review and test-engineer for a final test run.
Create a release manifest containing commit SHA, image digests, Terraform plan checksum, dataset snapshots, run IDs, prompt versions, model versions, test counts, and artifact checksums.
```

Spec final gate:
- `sbt clean check` succeeds from a clean checkout.
- Terraform validates and the archived plan matches the deployed environment or documented final state.
- README commands have been replayed.
- The bounded pipeline can be rerun.
- Query and evidence examples work.
- Final reviewer returns APPROVE.
- Cleanup script has been rehearsed in a safe environment.
- Release manifest is complete.

The spec's other requirements for these documents also apply: "README requirements", "Required deliverables" (D01 to D20), "Final report structure" (25 sections), "Demonstration requirements" (22 items), "Incident and rollback requirements" and "Cleanup requirements".

## Reconcile first
The accepted code and evidence are the source of truth. Before each part, the orchestrator reads the `human-gate.md` of every accepted phase, `docs/agents.md`, the current `README.md`, `modules/services/README.md` and its contract examples, the `scripts/` folder, and `infra/terraform/README.md`. Part B also reads `phase-14/`, `phase-15/` and `phase-16/` (gates, final reports, evidence). Where this prompt and the repository differ, the repository wins, and the difference goes in `orchestrator-notes.md`.

## Decisions
- **Z1. Part A documents** (after the Phase 13 gate; no results needed):
  - `docs/architecture.md`: a build-time diagram (the agentic factory: orchestrator, agents, hooks, gates) and a runtime diagram (DBLP and enrichment sources, EMR Hadoop, Spark, S3, Neptune, DynamoDB, S3 Vectors, the API on ECS behind API Gateway, the model providers), as Mermaid, with a paragraph on why each major technology is used (the spec rejects a product catalogue);
  - `docs/data-lineage.md`: one researcher traced from a DBLP record through the Hadoop outputs, entity resolution, the Spark graph and metrics, the Neptune load, the vectors, an evidence item and an answer claim, with the stable IDs and run IDs at each step;
  - `docs/threat-model.md`: the seven threats the spec names, each with the controls in the code (file references), the tests that cover it (from `phase-11/coverage-map.md`) and the residual risk;
  - `docs/service-limits.md`: each AWS service and quota the deployment depends on in us-east-1 (S3 Vectors, Neptune, EMR, ECS Fargate, DynamoDB, API Gateway), with the value, the value the configuration uses, the source page and the date checked. Values come from the `aws-docs` MCP server or are marked "not verified";
  - `docs/api.md`: the route reference from `modules/services/README.md` and the contract examples (routes, request and response fields, error codes, idempotency, auth modes), linking the examples rather than copying them;
  - `docs/runbook.md` and `docs/demo-script.md`: first drafts from the Phase 13 scripts (finished in Part B).
- **Z2. Part B documents** (after the Phase 16 gate):
  - `README.md`, complete against the spec's "README requirements", including the "Reproducing the agentic workflow" section (Z5);
  - `reports/final-report.md` with the spec's 25 sections in coherent paragraphs;
  - `docs/deliverables.md`, the deliverable index: D01 to D20, each with links to its files and evidence, or "not delivered" with the reason;
  - `docs/runbook.md` and `docs/demo-script.md`, finished;
  - `docs/evaluation.md` is Phase 16's. Part B only links it and fixes broken links.
- **Z3. Identity in the README.** The README gives the student's name. The university email address is typed into the README by the human, in wave B4, as a disclosed manual edit. No agent writes an email address anywhere. No personal email address, account ID or UIN appears in any file.
- **Z4. "Replay commands before documenting them."**
  - Local commands (format, compile, `sbt check`, packaging, the local smoke test, `terraform fmt` and `validate`, script `--help`): documentation-engineer runs each one in wave B2 and saves the output under `logs/replay/`.
  - AWS commands (plan, deploy, the bounded pipeline, experiments, cleanup): agents cannot run them (decision F). Each one is documented from the human's run in Phases 14 and 15, citing the record file and date. The README states which commands were replayed by whom.
- **Z5. Reproducing the agentic workflow** (the spec's "Submission logistics" requirement): how to start Claude Code in the repository, validate the agent system, invoke each required agent through the orchestrator, replay one bounded phase (name it: a phase whose replay needs no AWS and costs nothing), run the test and review gates, and compare the reproduced evidence with the archived run in `docs/agent-runs/`.
- **Z6. Results and claims.** Every number in the README and the final report links to its raw or derived evidence. Local, fixture and AWS results are labelled as such (A11). The EMR comparison is "resource scaling", not automatic elasticity (A6). Negative results stay. Optional parts not implemented are stated: OpenSearch, GitHub Actions, and any other.
- **Z7. The final report's factory sections** use the Phase 16 factory evaluation and distinguish, as the spec requires: agent-generated and accepted without change; repaired by another agent; manually edited (each disclosed edit, including Z3); and human-authored prompts, labels, decisions and explanations.
- **Z8. The demonstration.** `docs/demo-script.md` maps each of the spec's 22 demonstration items to a command, a file or a console view, and says which need the live AWS stack (Neptune query, DynamoDB record, S3 Vectors query, API query, evidence and explain, CloudWatch dashboard, scale-out and scale-in, failure and recovery). **Those segments are recorded while the stack is up, before the final cleanup.** The script tells the presenter to hide or crop the account ID in every console view and terminal.
- **Z9. Release manifest** (`reports/releases/release-manifest.json`, documentation-engineer, from records only):
  - `codeCommit`: the commit the final `sbt clean check` ran on. The manifest cannot hold the hash of the commit that contains it, so the final tag goes on the commit with the manifest, and the manifest names the code commit. Documentation-only commits after it change no built artifact;
  - the image digests and task-definition revisions from the deploy record, the approved Terraform plan's sha256, the dataset snapshot IDs and checksums, the pipeline and experiment run IDs, the sha256 of every file under `prompts/`, the model IDs (`claude-haiku-5-5`, `voyage-4-lite`) with their configuration, the test counts from the final log, and the sha256 of the evidence files;
  - a field that has no record is left empty and listed in the final report, not filled by hand.
- **Z10. The final review and test run.**
  - test-engineer: `git archive` of the code commit into an empty folder under `/tmp`, then `sbt clean check` there, alone. The log is the gate's first item.
  - code-reviewer: a read-only review of the whole repository with emphasis on documentation claims against the code and evidence, links, secrets and account IDs in any file, and the deliverable index. Severity scale of Phase 11. One repair round if REQUEST_CHANGES, then `review-report-2.md`.
- **Z11. Terraform and cleanup.** The final state is the one after the human's cleanup (Phase 15 or the end of this phase). `infra/terraform` still validates. The final report states the archived plan, what was deployed, what was destroyed and what was kept (the bootstrap state bucket, the evidence copies), with the before and after inventories (D20). The cleanup rehearsal is `cleanup.sh` in list mode, its output saved. Nothing required for grading is deleted before it is archived in the repository.
- **Z12. The human's steps at the end:** the email line (Z3), the demo recording (Z8), the final cleanup and second inventory, the final tag (`git tag`), push, and the submission. Agents never commit, tag or push.
- **Z13. Part A runs in its own worktree (human decision, 2026-11-22).** This is the one allowed exception to "one Claude session at a time in the repository": Part A runs while Phases 14 to 16 use the main checkout.
  - **Setup, by the human, after the Phase 13 gate commit is pushed:** a git worktree at `~/scholarchain-p17a` on the branch `phase-17-part-a`, from that commit. The human copies this prompt into it, because `docs/agent-runs/phase-17/` is untracked in the main checkout. The worktree's code equals the commit that passed the Phase 13 gate, so the human also creates the test marker there after the checkout. The test hook still refuses any later change to a checked path.
  - **The worktree session writes only** the Part A files of Z1 and `docs/agent-runs/phase-17/`. It runs no `sbt` at all, because the main checkout may be running one. If the test hook asks for an `sbt check`, it stops and reports this. It runs no `git` command that writes, and makes no AWS, Anthropic or Voyage call. The `aws-docs` MCP server is allowed for Z1's service limits.
  - **Facts that only Phases 14 to 16 produce** (the API URL, image digests, measured numbers, run IDs) are written as `(Part B)` placeholders, never guessed.
  - **The main-checkout sessions** do not touch the Part A files.
  - **Merge, by the human, between phases while no session runs in the main checkout:**
    - commit the Part A files in the worktree by explicit paths;
    - in the main checkout, move the untracked `docs/agent-runs/phase-17/prompt.md` aside (the branch has the same file);
    - merge `phase-17-part-a` with `--no-ff`, then remove the worktree.
  - Part B runs in the main checkout after the merge.

## Waves
- **Part A, after the Phase 13 gate:**
  - **A1, documentation-engineer:** the Part A documents (Z1). It writes only `docs/**` (not `docs/agents.md`, `docs/agent-runs/**` or `docs/incidents/**`). These paths are not checked by the test hook, so no `sbt check` is needed. It runs in its own git worktree while other phases use the main checkout (Z13).
  - **A2, code-reviewer:** a short review of the Part A documents against the code. Findings are fixed in Part B.
- **Part B, after the Phase 16 gate:**
  - **B1, documentation-engineer:** the Part B documents (Z2) and the Part A fixes.
  - **B2, documentation-engineer:** the local command replay (Z4) and a link check (every relative link resolves), with the logs saved.
  - **B3, test-engineer and code-reviewer, in series:** the clean-checkout `sbt clean check`, then the final review (Z10). One repair round if needed.
  - **B4, documentation-engineer:** the release manifest (Z9) from the final records.
  - **B4, the human:** Z12.

## Rules
- Files change only through Write or Edit.
- No AWS, Anthropic or Voyage call by any agent. No agent reads, prints or logs `ANTHROPIC_API_KEY` or `VOYAGE_API_KEY`.
- No change to code, tests, prompts, Terraform, scripts or constitutional files in this phase. A defect found in them goes to the human and is listed as a known limit.
- No account ID, email address or key in any file. The account ID appears as `<account-id>`.
- No results invented, rounded up or dropped.
- One sbt process at a time.
- **Report file lists:** each `FILES CREATED` and `FILES MODIFIED` entry is a full repo-relative path, with no `...` shorthand and no `target/` paths. Build outputs and logs go under a separate `OUTPUTS` heading.
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-<wave>.md`.
- `review-report-a.md` (Part A), `review-report.md` and `review-report-2.md` (Part B).
- Logs: `logs/replay/` (Z4), `logs/link-check.log`, `logs/clean-checkout-check.log`, `logs/cleanup-rehearsal.log`.
- `reports/releases/release-manifest.json`.
- `final-report.md`: the gate items one by one with their evidence, the deliverable index status, the manual edits, and the remaining risks.
- Stop at the human gate.
