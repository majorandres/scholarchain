# Agent run evidence

This directory is the phase record for the ScholarChain agentic build. It lets a grader
answer, for every phase: what was asked, which agent did the work, what it reported, what was
tested and reviewed, what the human decided, what was changed by hand, and which commit was
accepted.

Everything under `docs/agent-runs/**` is human-owned evidence. The orchestrator may save agent
final reports here verbatim. No agent may write or rewrite a human decision. factory-engineer
drafted this file once, in phase-01, under an explicit work-order authorization. After
ratification it is human-owned, and only the human changes it.

## Hidden model reasoning is not stored

This repository never stores hidden model reasoning: no chain-of-thought, no extended-thinking
or reasoning blocks, and no private deliberation. The phase record holds only:

- the exact work order,
- the agent's final report,
- deterministic command output,
- test and review findings,
- the human decision.

If a terminal capture is saved, it must contain only visible prompts, tool calls, tool
output, and final messages. Remove any reasoning content before committing it.

## Directory layout

One directory per phase, numbered with two digits: `phase-00` through `phase-17`.

```text
docs/agent-runs/
  README.md                  this file
  phase-NN/
    prompt.md                always
    agent-report.md          always (see "Split invocations")
    review-report.md         when the phase gate requires code-reviewer
    test-report.md           when the phase gate requires test-engineer
    repair-01.md             one file per repair round, when there is a repair
    toolchain-versions.txt   when any recorded tool version changed since the last record
    human-gate.md            always
    commit.txt               always
```

## Files

| File | Written by | Contents |
|---|---|---|
| `prompt.md` | human | The exact work order sent to the orchestrator, verbatim, including any phase-specific decisions. |
| `agent-report.md` | orchestrator saves; agent produced | The owning agent's final report, verbatim, using the report contract in `CLAUDE.md`. Do not edit or summarize it. |
| `review-report.md` | orchestrator saves; code-reviewer produced | The reviewer's verdict (`APPROVE` or `REQUEST_CHANGES`) with every finding: severity, file and line, failing input, impact, and owning agent. |
| `test-report.md` | orchestrator saves; test-engineer produced | Exact pass and fail counts, failures, coverage by requirement, and the profile each suite ran under. |
| `repair-NN.md` | human | Why the repair was needed, the exact repair work order (verbatim), which owner received it, and the rerun evidence. |
| `toolchain-versions.txt` | human | Deterministic output of the version commands (see below). |
| `human-gate.md` | human | The ratification record. Use the template below. |
| `commit.txt` | human | The full SHA of the accepted commit, alone on one line. |

### Split invocations

Some phases delegate to more than one agent, or invoke one agent several times. Save one
report per invocation as `agent-report-<suffix>.md`, where the suffix is the agent name or
the group, for example `agent-report-dataset-engineer.md` or `agent-report-group-1.md`. List
every report file in `human-gate.md`.

### Toolchain version record

Record the output of these commands. Record again whenever a version changes.

```text
date -u
claude --version
java -version
sbt --script-version
terraform version
aws --version
git --version
python3 --version
```

Also record the model configuration in use, and the Scala version once Phase 2 pins it.

## Phase procedure and commits

1. The human opens a fresh orchestrator session and saves the work order as `prompt.md`.
2. The orchestrator invokes the owning agent or agents. It saves each final report.
3. When the gate requires them, the orchestrator invokes test-engineer and code-reviewer and
   saves their reports. Findings go to the owning agent and are recorded as `repair-NN.md`.
4. The human reviews, writes `human-gate.md`, and commits the accepted phase. The commit
   message names the phase and the owning agent, for example
   `phase-06 spark-engineer: add graph construction and analytics`.
5. The human writes the accepted SHA to `commit.txt` in a follow-up commit, for example
   `phase-NN human: record accepted commit hash`.
6. The next phase starts in a fresh session.

## Manual-change disclosure

Manual editing is allowed but must be disclosed in `human-gate.md`. The final report
classifies every artifact as one of:

- agent-generated and accepted without change,
- agent-generated and repaired by another agent,
- agent-generated and manually edited,
- human-authored (prompts, labels, decisions, explanations).

## `human-gate.md` template

```markdown
# Phase NN: Human gate

- Phase: NN, <phase title>
- Reviewer: <full name>
- Date: <YYYY-MM-DD>
- Model: <model name and ID used by the orchestrator and subagents>
- Permission mode: <for example: default, every action approved manually>

## What was reviewed
<Files, diffs, reports, and command output reviewed, and the criteria used
(for example, the phase gate in the specification). List every agent-report, review-report,
test-report, and repair file for this phase.>

## Decision
<ACCEPTED | ACCEPTED after repair-NN | REJECTED>, with what was accepted or rejected and why.

## Process notes
<Interruptions, restarted sessions, re-sent work orders, repair rounds, probe results, and
anything else a grader needs to replay the phase.>

## Manual changes
<Every manual edit, by file, with the reason. Write "None" if there were none.>

## Remaining risk
<Known gaps, deferred items, and the phase that will address each one.>

## Accepted commit
<Full SHA, or "See commit.txt".>
```
