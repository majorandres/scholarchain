# Phase 01 — Repair 03

## Reason
At ratification, two MCP servers failed to start. The human diagnosed both outside Claude Code:
- terraform-mcp-server failed because `uvx` resolved the `mcp` package to 2.x, an unpinned transitive dependency.
- the aws-api server failed on its `AWS_API_MCP_WORKING_DIR` setting.

The human tested both fixes outside Claude Code before this work order.

## Repair work order
Repair round 3 for factory-engineer (labelled diffs, nothing else changed):
- A. .mcp.json: remove `AWS_API_MCP_WORKING_DIR` from the aws-api server.
- B. .mcp.json: add `--with "mcp<2"` to all three `uvx` servers. Server versions unchanged; github untouched.
- C. docs/agents.md: update the MCP table's Launch, Pinned version and environment columns, and add a risk note on the transitive dependency.

Do not start any MCP server. Re-run JSON parsing, the agent-file validator and the hook checks, and include the full diff.

## Result
Fixed as labelled diffs; only .mcp.json and docs/agents.md changed. JSON parse, the validator (18 agents) and a 56-point MCP audit passed. Agent report: agent-report-repair-03.md.
Follow-up carried into repair-04: the `mcp<2` constraint broke aws-docs, which requires `mcp>=2.1`.

<!-- Reconstructed on 2026-11-11 from agent-report-repair-03.md and the human's notes. The original work order was given in chat and not saved as a file. -->
