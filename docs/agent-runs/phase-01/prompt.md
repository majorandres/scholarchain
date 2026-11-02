Use the factory-engineer agent to create the complete ScholarChain agent system from the authority matrix in the course project specification.

Create:

1. CLAUDE.md
- Identify ScholarChain as a Scala 3, Hadoop, Spark, AWS, Graph-RAG project.
- Define module dependency boundaries.
- Define sbt check as the repository definition of done.
- State the one-owner-per-artifact rule.
- Require feature tests for every behavior change.
- Require provenance for every data transformation and runtime claim.
- Require secrets only through Secrets Manager or approved local placeholders.
- Require all AWS infrastructure through Terraform.
- Forbid direct cloud-console mutation as an implementation path.
- Import docs/agents.md.

2. docs/agents.md
- Transcribe the complete artifact ownership table for all required agents.
- Add a lifecycle-to-agent routing table.
- Add escalation rules for constitutional changes, data destruction, security changes, Terraform apply, deployment, expensive scale changes, and ambiguous ownership.
- State that subagents do not invoke one another and that all routing passes through the orchestrator.

3. All remaining .claude/agents/*.md files
- Use precise routing descriptions in the vocabulary of this project.
- Use the narrowest practical tools field.
- Give code-reviewer no Edit or Write tool.
- Give infra-engineer authoring and read-only cloud inspection tools but no apply or live deployment authority.
- Give deploy-engineer execution authority only through approved scripts and approved environments.
- Give test-engineer write access only to test territories.
- Require each agent to decline and route out-of-scope work.
- Include a structured report contract.

4. .claude/settings.json and hooks
- PostToolUse formatter for Scala writes.
- PreToolUse dangerous-command guard.
- Stop hook requiring current tests after source changes.
- Agent-file validation hook or script.
- Explicit allow and deny lists.
- Deny reads of secrets and .env files.
- Deny terraform apply and destroy.
- Deny force push.
- Deny destructive S3, DynamoDB, Neptune, S3 Vectors, ECR, KMS, and EMR commands.

5. .mcp.json
- GitHub access.
- AWS API inspection with no unrestricted write authority.
- Terraform documentation or provider inspection.
- AWS documentation access where available.
- Document every server's trust boundary and environment variables.

6. .claude/commands
- deploy, rollback, incident, run-pipeline, and experiment commands.
- Every command must name the responsible agent and gates.

7. docs/agent-runs/README.md
- Define the phase evidence format.
- State that hidden model reasoning is not stored.

Do not create build files or application source.

Validate every JSON file with a parser, every shell script with bash -n, all hook executable bits, all agent frontmatter, unique agent names, ownership completeness, routing collisions, routing orphans, and reviewer tool fences.

Present the complete diff, per-file authority justification, audit results, validation output, and post-ratification probe instructions. Stop for human ratification.

---

## ScholarChain-specific decisions (ratified by the human architect for this phase)

A. Authority matrix source.
The ratified authority matrix for this phase is the course specification at
/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain/README.md
(upstream: https://github.com/0x1DOCD00D/ScholarChain at commit a139f4a).
Use its sections "The reference agentic control model", "Agent authority and ownership matrix", "Required factory artifacts", "Required hook and permission behavior", "Required MCP policy", "Recommended repository layout", and "Agent submission and reproducibility requirements". Read them; do not paraphrase from memory. The reference implementation at /mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial/ may be read for patterns only; do not copy TaskForge-specific content.

B. Test ownership (resolves a one-writer ambiguity in the spec).
- Each implementation agent owns the unit and contract tests inside its own module: modules/<module>/src/test/** belongs to the same agent that owns modules/<module>/src/main/**.
- test-engineer owns tests/** (contracts, integration, end-to-end, adversarial) and may not edit modules/*/src/test/** or any production source.
- Record this explicitly in docs/agents.md.

C. Model pins.
Add a model field to every agent's frontmatter:
- factory-engineer and code-reviewer: claude-opus-5-5
- deploy-engineer and dependency-updater: claude-haiku-5-5
- all other agents: claude-sonnet-5-5
Verify whether the installed Claude Code version accepts full model IDs in agent frontmatter. If it does not, use the aliases opus, haiku, and sonnet, and report the resolved IDs under ASSUMPTIONS.

D. Stop and SubagentStop.
The test-marker check must run on both the Stop and the SubagentStop events, with the stop_hook_active loop guard on both.

E. Secret and credential protection (extends the floor).
- Deny Read of: .env and .env.*, secrets/**, ~/.aws/**, /mnt/c/Users/*/.aws/**, ~/.ssh/**, *.pem, *.key, *.tfstate and *.tfstate.backup, and any generated credential files.
- The PreToolUse guard must also block Bash commands that read those paths (for example cat, less, head, cp, or grep against ~/.aws/credentials).

F. AWS profile separation.
- Agents and MCP servers use only the read-only profile scholarchain-ro.
- The guard must block any agent Bash command that uses the admin profile: --profile scholarchain (exactly, not scholarchain-ro), or AWS_PROFILE=scholarchain.
- Admin-profile operations, including terraform apply, are performed by the human in a separate terminal.

G. Constitutional-file protection.
Block direct modification of ratified constitutional files by non-factory agents using the strongest mechanism the installed Claude Code version supports. Inspect the hook input fields actually available, and report the mechanism and its limits under RISKS.

H. Required hook scripts by name.
.claude/hooks/guard-dangerous.sh, .claude/hooks/format-scala.sh, .claude/hooks/verify-tests-ran.sh, and .claude/hooks/validate-agent-files.sh.

I. Probe substitution.
The specification's probe 1 names feature-implementer, which does not exist in ScholarChain. Replace it with: ask spark-engineer to edit build.sbt; it must refuse and route to build-engineer. Keep the other five probes. The probe instructions must use only safe forms, for example echo 'terraform destroy', so no probe actually executes a destructive command.

J. Phase evidence template.
docs/agent-runs/README.md must include a human-gate.md template with these fields: phase, reviewer, date, model, permission mode, what was reviewed, decision, process notes, manual changes, remaining risk, and accepted commit.

K. MCP prerequisites.
For every MCP server, list the local executable it needs (for example uvx or npx) and every environment variable by name, with no values. If a prerequisite is missing on this machine, report it under MANUAL ACTION REQUIRED instead of working around it.

L. Delivery in three groups.
Orchestrator: invoke the factory-engineer three separate times, one group per invocation. After each invocation, show the human its full report and wait for an explicit go-ahead before starting the next. Pass the previous group's report into the next invocation's work order.
- Group 1: CLAUDE.md, docs/agents.md, docs/agent-runs/README.md.
- Group 2: the remaining 17 agent files.
- Group 3: settings.json, hooks, .mcp.json, and commands, followed by all validations and audits across the complete agent system.
After Group 3, save this work order as docs/agent-runs/phase-01/prompt.md and each invocation's final report as docs/agent-runs/phase-01/agent-report-group-1.md, agent-report-group-2.md, and agent-report-group-3.md. Do not create human-gate.md or commit.txt; those belong to the human.
