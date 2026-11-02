# Phase 01 — Repair 01

## Reason
Pre-ratification review found: (1) hadoop→entityResolution edge would leak storage onto hadoop's
classpath; (2) .mcp.json used unverified package versions and a non-existent Docker image;
(3) guard did not block environment/secret printing.

## Repair work order
Decisions:
2. Orchestrator write fence confirmed.
3. Guard false positives accepted for now; record as a risk to revisit if it blocks legitimate work in Phase 2.

Repair round 1 for the factory-engineer (labelled diffs, nothing else changed):
1. CLAUDE.md and docs/agents.md: add a dependency-free sub-project entityResolutionKeys (path modules/entity-resolution/keys), depending only on core and owned by entity-resolution-engineer, holding blocking-key and match-feature functions. hadoop may depend on entityResolutionKeys but not on entityResolution. Module wiring is build-engineer's in Phase 2.
2. .mcp.json: use only verified packages and no Docker. Human-verified on PyPI today: awslabs.aws-api-mcp-server 1.6.0, awslabs.aws-documentation-mcp-server 1.2.4, awslabs.terraform-mcp-server 1.0.18, all run with uvx and pinned exactly. GitHub: use the hosted HTTP endpoint https://api.githubcopilot.com/mcp/ with the token from env var GITHUB_PERSONAL_ACCESS_TOKEN; the Docker image tag v0.13.0 does not exist. Before writing, confirm each server's read-only configuration option from its official documentation (for example the AWS API server's read-only mode and GitHub's read-only mode), and cite the source in the report. AWS servers use AWS_PROFILE=scholarchain-ro and AWS_REGION=us-east-1.
3. The guard should also block agent commands that print environment variables or secrets (env, printenv, set, echo of $GITHUB_PERSONAL_ACCESS_TOKEN or AWS_*SECRET*).
Re-run all validations and include the full diff of the changed files in the report.


## Result
Fixed as labelled diffs; all validations re-run and passed. Agent report: agent-report-repair-01.md.
Follow-ups carried into repair-02: entityResolution→entityResolutionKeys edge; build-engineer description.

