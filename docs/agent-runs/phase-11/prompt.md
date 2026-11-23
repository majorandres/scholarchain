# Phase 11 — Adversarial testing and full repository review

Work order: the course specification's Phase 11 text (README.md "Phase 11"), quoted verbatim below. It is followed by the ScholarChain decisions T1 to T10, which refine the spec text and take precedence where the two differ.

Phases 0 to 10 and 12 are accepted (their `human-gate.md`). The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`) applies.

```text
Use the test-engineer agent on the complete ScholarChain repository produced through Phase 10.

Add adversarial tests without modifying production code.

Required categories:
- Malformed and truncated DBLP XML.
- Unicode normalization and confusable characters.
- Duplicate and conflicting DOI records.
- Common author names and reordered author lists.
- Very large blocking groups.
- Coauthor edges with unresolved or conflicting researcher endpoints.
- Empty and disconnected graphs.
- Distinct-degree, component, shortest-path, bridge, and k-core known-graph cases.
- Large-team pair expansion and common-name researcher-resolution cases.
- Missing topic, institution, abstract, or researcher-profile metadata.
- Duplicate vector keys and stale model versions.
- Prompt injection in title, abstract, and full-text chunks.
- LLM malformed JSON and fabricated identifiers.
- Unsupported answer claims.
- Neptune timeout.
- DynamoDB conditional-write conflict.
- S3 Vectors throttling or transient failure.
- Replayed workflow and idempotency.
- API authentication, authorization, malformed bodies, and timeouts.
- Logging redaction.
- Configuration omissions.

Run all tests that do not require live AWS. Run bounded AWS integration tests only under the approved profile.
Leave any production defect exposed by a failing test. Report it to the owning agent instead of changing production code.
Report exact test counts, failures, coverage by requirement, and residual risks.
```

```text
Use the code-reviewer agent to perform an adversarial read-only review of the complete repository and the full current diff.

Review in this order:
1. Correctness and data loss.
2. Contract and schema drift.
3. Artifact ownership violations.
4. Security, secrets, IAM assumptions, and injection risks.
5. Hadoop and Spark distribution mistakes.
6. Entity-resolution over-merging and unreported uncertainty.
7. Storage idempotency and provenance.
8. RAG grounding and unsupported claims.
9. API behavior and failure handling.
10. Tests that would pass even if the behavior were broken.
11. Documentation claims not supported by implementation.
12. Cost and cleanup risks.

Verify every candidate finding against the actual files before reporting it.
For each finding provide severity, file and line, concrete failure input, expected impact, and owning agent.
Return APPROVE or REQUEST_CHANGES. Do not edit any file.
```

Repair loop (spec):

```text
1. Orchestrator groups findings by owner.
2. Each owning agent receives only its findings plus necessary context.
3. Agent fixes its owned artifacts and runs its gate.
4. Test engineer reruns relevant adversarial tests.
5. Code reviewer rereads the complete diff.
6. Repeat until APPROVE or human escalation.
```

Spec gate:
- No critical or major verified finding remains.
- Every production behavior has a relevant test.
- All tests pass under their declared profiles.
- No reviewer wrote production code.
- Repair records identify owners and rerun evidence.

## Reconcile first
The accepted code through Phase 10 is the source of truth. Before wave 0, the orchestrator reads:
- `phase-10/human-gate.md` and `phase-10/decisions.md`, and the Phase 9 gate (`phase-09/human-gate.md`, H1 to H16);
- the "Dispositions" and "Known limits" sections of every earlier `human-gate.md`.

Items those gates already carried to Phase 13 or listed as known limits are **known**. Tests and the review may confirm them, but they are not new findings and do not block this gate, unless the evidence shows the disposition itself is wrong. The Phase 9 items R1 to R4 are in this group.

Where this prompt names a class, file or key differently from the code, the code wins, and the difference goes in `orchestrator-notes.md`.

## Decisions
- **T1. Map before writing.** Most categories already have tests from Phases 4 to 10, mainly `tests/adversarial/**` (including the Phase 9 Q15 suite), `tests/integration/**` and the module test trees. test-engineer's first deliverable is `coverage-map.md`: one row per spec category, with:
  - the existing test files and test names that cover it, read, not guessed from file names;
  - a verdict: **COVERED**, **WEAK** (a test exists but would pass if the behavior broke, which is review item 10) or **GAP**;
  - for WEAK and GAP, the test to add and the production code it exercises.

  New tests go only where the map says WEAK or GAP. Copying coverage that exists wastes the gate's time.
- **T2. A starting hint (unverified).** A keyword search of test file names and contents on 2026-11-22 suggests:
  - **Likely covered:** malformed XML (`MalformedXmlSpec`), Unicode (`UnicodeEntitySpec`, `TextSpec`), duplicate DOIs (`DuplicateIdentifierSpec`, `ExactIdentifierSpec`), common names (`CommonNamesSpec`), giant teams (`GiantTeamSpec`), oversize blocks (`BlockingSpec`, `R2OversizeSpec`), injection (`Q15InjectedDataSpec`, `Q15InjectionQuestionSpec`), model output (`Q15ModelOutputSpec`), secrets (`Q15SecretsSpec`), Neptune timeout and conditional writes and throttling (`Phase10FailureSpec`, `AwsAdapterSpec`, `S3VectorsAdapterSpec`), k-core (`Wave2Spec`, `R2MinorSpec`).
  - **Possible gaps:** reordered author lists; a distinct-degree known-graph case; logging redaction outside Q15; configuration omissions; API authentication and malformed bodies from outside `modules/services` (Phase 10's own tests are the module owner's).
  - The search matched words, not behavior, so T1's map decides.
- **T3. Where new tests go.** test-engineer writes only `tests/**`:
  - `tests/adversarial/` for the categories;
  - `tests/integration/` for cross-module and API cases through real HTTP on `127.0.0.1` with fakes, as in Phase 10 wave 3.

  It never edits `modules/*/src/test/**` or production code. A WEAK module test is reported to its module owner with the input that would slip past it.
- **T4. Spark tests.** `tests/**` checks Spark only through versioned output files and local fixtures (decision X-06-2). The known-graph cases (distinct degree, components, shortest path, bridges, k-core) use a small fixture graph with hand-computed answers, written in the test. A gap inside Spark's own logic is a WEAK finding for spark-engineer, not a test in `tests/**`.
- **T5. A failing test that shows a production defect stays in place.**
  - **Never hide it:** no `ignore`, `pending`, `assume` or tag that removes it from `sbt check`.
  - **The test hook:** `sbt check` then fails, the marker is not updated, and `verify-tests-ran.sh` refuses test-engineer's stop. That is expected. test-engineer saves the red log, lists each defect (test name, input, expected and actual result, owning agent) and ends with `STATUS: BLOCKED-ON` quoting the hook message, as the hook allows. It never touches the marker and never works around the hook.
  - **The orchestrator** then routes each defect to its owner (repair loop step 2). The owner's fix turns `sbt check` green.
  - **A defect under `modules/entity-resolution/**` (A8)** cannot be fixed in this course. The test is changed to assert the current behavior with a comment naming the known limit, and the defect goes in the final report's residual risks. The human confirms it at the gate.
  - **A defect in a constitutional file** (hooks, agents, settings) goes to the human as a Phase 13 factory-engineer item. It is not fixed in this phase.
- **T6. AWS.** Terraform is not applied yet, so no live AWS resource exists. AWS-tagged tests (`Aws`, `AwsIntegration`) stay excluded, as `build.sbt` already does. The final report lists them, with the command, for the human to run in Phase 14 under the approved read-only profile. No agent runs an AWS call.
- **T7. The review is bounded.**
  - **Scope:** the complete repository, read in the spec's order 1 to 12, plus the full diff of this phase against the Phase 10 accepted commit (`phase-10/commit.txt`).
  - **Coverage record:** for each of the 12 items, the report lists the files read. "Not reviewed" is allowed if it is stated, with the reason.
  - **Severity:** critical (data loss, secret exposure, wrong answer presented as verified), major (a spec requirement or decision broken), minor (everything else).
  - **Verify:** each finding is checked against the file and line before it is reported.
  - **Known items:** listed under a separate heading, not as findings (see "Reconcile first").
- **T8. Repairs.**
  - **Rounds:** at most two repair rounds. If a critical or major finding remains after the second, stop for the human.
  - **Minors:** fixed if the owner can do it inside the round without a new test infrastructure. Otherwise they are carried to Phase 13 by name.
  - **Records:** each round writes `repair-NN.md`: the findings, the owner, the files changed, the test shown failing first and then passing, and the `sbt check` log.
- **T9. The recording and the benchmarks do not change.** `recording-v1.jsonl` (sha256 `94a30fde…`), `benchmark-v1.jsonl` and `world.json` stay byte-identical. Tests use `ReplayLlm` with recorded questions or a deterministic fake `LlmPort`. No new recording.
- **T10. Exact counts.** The final report gives, from the final `sbt check` log: the tests per module and per `tests/` folder, passed, failed and excluded by tag, and the new tests added in this phase.

## Waves
- **Wave 0, test-engineer:** `coverage-map.md` (T1). No test written yet. No sbt run needed. The orchestrator reads the map and confirms which WEAK and GAP rows to fill before wave 1.
- **Wave 1, test-engineer:** the new tests (T3, T4), then one `sbt check`, with the log saved. Green ends the wave. Red ends it as T5 says.
- **Wave 2, owners (only if wave 1 found defects):** one owner at a time, in series, one sbt at a time. Each fixes only its own findings, shows the test failing first, and runs `sbt check`. test-engineer then reruns `sbt check` and records the counts. Repair round 1 (`repair-01.md`).
- **Wave 3, code-reviewer:** the review (T7). Save it as `review-report.md`.
- **Wave 4 (only if REQUEST_CHANGES):** the repair loop, T8, then the reviewer rereads the full diff and saves `review-report-2.md`.

Gate: the final `sbt check` ran after every change, alone, and ends in `[success]`.

## Rules
- Files change only through Write or Edit. scalafmt on an agent's own files counts as a tool.
- No AWS call. No Anthropic or Voyage call. `curl` only to `127.0.0.1`.
- No agent reads, prints or logs `ANTHROPIC_API_KEY` or `VOYAGE_API_KEY`. Test keys are fake and named as such (as `SENTINEL-q15` does).
- No change under `modules/entity-resolution/**` (A8). No Terraform change. No change to constitutional files.
- No new library dependency.
- code-reviewer writes nothing. The orchestrator saves its verdict verbatim.
- One sbt process at a time. Identify a running sbt by its java process, not by text.
- **Report file lists:** each `FILES CREATED` and `FILES MODIFIED` entry is a full repo-relative path, with no `...` shorthand and no `target/` paths. Build outputs and logs go under a separate `OUTPUTS` heading.
- Commit nothing.

## Evidence
- `coverage-map.md`, updated at the end with the final verdict per category.
- Reports: `agent-report-<agent>-w<N>.md`.
- `review-report.md` (and `review-report-2.md` if there is a second review).
- `repair-NN.md` per repair round.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of `tests/` and each module a repair touched.
- Logs: `logs/phase-11-validation.log`, with the final `sbt check`, `git status --short`, and the T10 counts.
- `final-report.md`: test counts (T10), coverage by category, the defects found and their fixes, the residual risks, and the AWS tests left for Phase 14 (T6).
- Stop at the human gate.
