# Phase 01 — Repair 02

## Reason
Two small follow-ups from repair-01: entityResolution could not call its own keys module, and
build-engineer's description listed only seven projects.

## Repair work order
Decisions:
1. Yes: entityResolution may depend on entityResolutionKeys (acyclic).
2. Yes: update build-engineer's description to list all eight projects including entityResolutionKeys.
3. Keep the Terraform MCP server as configured (required by work order item 5). Record its unpinned transitive dependencies as a known risk.
4. Keep awslabs.aws-api-mcp-server 1.6.0 for now; record the deprecation as a known risk to revisit in Phase 12 with a separately verified replacement.

Run repair round 2 for items 1 and 2 only, as labelled diffs, re-run all validations, and save the report as docs/agent-runs/phase-01/agent-report-repair-02.md.


## Result
Diffs A and B applied; optional Diff C (entityResolutionKeys test/compile/scalafmt commands for
entity-resolution-engineer) approved. All validations re-run and passed.
Agent report: agent-report-repair-02.md.
