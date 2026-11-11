# Phase 01 — Repair 04

## Reason
After repair-03, the aws-docs MCP server no longer started. aws-documentation-mcp-server 1.2.4 declares `mcp>=2.1.0,<3.0.0`, so the repair-03 constraint `--with "mcp<2"` was unsatisfiable and `uv` found no solution. The human confirmed outside Claude Code that aws-docs starts without the constraint.

## Repair work order
Repair round 4 for factory-engineer (labelled diffs, nothing else changed):
- .mcp.json: remove `--with "mcp<2"` from the aws-docs server only. aws-api and terraform keep it.
- docs/agents.md: correct the MCP section to match, and record that aws-docs resolves `mcp` 2.x within its own declared bound, which is still an unpinned transitive range.

Do not start any MCP server. Re-run JSON parsing, the agent-file validator and the hook checks, and include the full diff.

## Result
Fixed as labelled diffs; only .mcp.json and docs/agents.md changed. JSON parse, the validator (18 agents) and a 73-point MCP audit passed. Agent report: agent-report-repair-04.md.

<!-- Reconstructed on 2026-11-11 from agent-report-repair-04.md and the human's notes. The original work order was given in chat and not saved as a file. -->
