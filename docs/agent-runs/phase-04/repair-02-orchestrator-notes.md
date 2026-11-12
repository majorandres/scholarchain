# Phase 04 repair-02 — orchestrator notes

Recorded by the orchestrator (main session), 2026-11-12. These notes record routing. They do not change decisions.md.

## Diff baseline

- Phase 4 is still uncommitted, so the `diff-*-repair-02.patch` files are repair-only diffs, as in repair-01. Each is made with `git diff --no-index` between a pre-repair snapshot and the current files.
- The snapshot was taken before Wave A at 2026-11-12T12:22:25-06:00, in this session's scratchpad (`.../03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/baseline/`). It holds the 151 files that `git ls-files -co --exclude-standard` lists, except `docs/agent-runs/**` and `.claude/**`.
- The guard blocked the orchestrator's first snapshot command (class M1). The command's `grep -v` filter pattern named the protected local-settings file. The rerun filters on the `.claude/` prefix instead and never names that file. Nothing under `.claude/` was read or written.

## Wave A to B

- After Wave A, `sbt check` exited 1 (log: `logs/repair-02-waveA-check.txt`).
  - It failed only on 7 hadoop tests in five specs: DblpParserSpec, DblpMappingSpec, DblpExtractJobSpec, DblpInputFormatSpec and DblpInputJobSpec.
  - The cause is P4-24. dataset-engineer added two non-person homepage records, so the real sample grew from 23 to 25 records. Those tests hard-code 23.
  - Core passed (149 on Scala 3 and on 2.12, per the domain report), as did entityResolutionKeys and sparkAnalytics.
  - integrationTests did not run, because the check stops at `hadoop / Test / test`.
- Both Wave A agents ran in parallel. Each saw the other's change, so domain-engineer's report is BLOCKED-ON hadoop-engineer for the same 7 tests.
- The orchestrator routes these to hadoop-engineer in Wave B:
  - the 7 sample-count tests, updated together with the P4-24 tests;
  - domain-engineer's risk 2: `HadoopSettings.fromEnv` (Params.scala) repeats the HadoopConfig validation without the new look-behind > markup rule.
- The same pattern happened in repair-01, Wave A to B.

## Wave B to C

- hadoop-engineer reports the hadoop module green (184 passed). `sbt check` fails only in integrationTests: 15 of 126 tests.
  - The cause is P4-23. DuplicateIdentifierSpec (ADV-4.01 to 4.14) and MalformedXmlSpec (ADV-1.21) call J01 with several inputs and no per-input labels, which J01 now refuses.
  - The fix is test-only, so the orchestrator routes it to test-engineer in Wave C, as the repair-01 Wave C rule allows ("a test broken by a P4 decision is updated to the decided behaviour").
- For the human gate: hadoop-engineer's P4-24 assumption 1. A non-person homepage's SourceRecordDetails stays in `source-record-details/`, like every record, and is also written to `non-person-homepages/`. The agent says writing it only to the new directory is a one-line change. The orchestrator leaves this as built and flags it for the reviewer and the human.
- hadoop-engineer disclosed two no-op shell commands that wrote no file: an empty `python3 -I -` heredoc, and `cat > /dev/null <<EOF`.

## Wave C to D

- test-engineer reports that `sbt check` passes: integrationTests 130/130, hadoop 184, keys 54, core 149.
- **Orchestrator routing error, corrected.** The repair-02 work order asks test-engineer to show the ADV-9.04 failure "with a temporary local edit that you then revert". The orchestrator's Wave C brief passed this on as an edit to `BlockingJobs.scala`, which is outside test-engineer's fence. The guard refused the edit (class W1), which is correct. test-engineer did not try another route, and the file was never modified.
- So the mutation evidence moves to hadoop-engineer, the file's owner, at the start of Wave D. test-engineer specified three mutations, each reverted after its run:
  - M1: remove `exact-truncated` from the never-dropped list. ADV-9.04 must fail.
  - M2: do not read `oversize-groups/`. ADV-9.04 must fail.
  - M3: spill only non-collapsed buffered members. ADV-10.01 and ADV-10.03 must fail.
- **The Wave C check, run by the orchestrator** (log: `logs/repair-02-waveC-check.txt`). Exit 0. core 149 (Scala 3 and 2.12), entityResolutionKeys 54, hadoop 184, integrationTests 130. It ended with "Test marker updated after 9 passing test tasks".
  - test-engineer's own confirming run used `timeout 595`, and it was still running when the orchestrator's run started. A second test-engineer run then started about 6 seconds after the orchestrator's.
  - For a while two sbt builds ran at once. The log repeats some test totals, which suggests the two runs shared one sbt server. Every total in the log has 0 failures.
  - The guard blocked the orchestrator's first log command (W4, a relative redirect target after a pipeline). The rerun used an absolute target, the fix the guard names.
- Wave D is split into two hadoop-engineer runs, each with a fresh context:
  - D1: the mutations, deleting `requireLabels`, and `sbt check`. Report: `agent-report-hadoop-repair-02-waveD.md`.
  - D2: sample runs A to D, then the tier-small chain in the background with a 3-hour ceiling. Report: `agent-report-hadoop-repair-02-runs.md`.

## Wave D and the review

- **D1.** Mutations M1 to M3 each made the expected tests fail: M1 and M2 broke ADV-9.04, and M3 broke ADV-10.01 and ADV-10.03. Each was reverted, and `cmp` showed the file identical. `requireLabels` was deleted. `sbt check` passed.
  - The D1 report's table labels core as "2.13/3 cross". That is a typo in the report: the cross-build is Scala 3 and 2.12, per CLAUDE.md. The report is saved verbatim.
- **D2.**
  - Sample runs: A = B (102 directories compared), and C differs.
  - Tier-small: J01 to J09 completed, exit 0, in 4,581 s, under the 3-hour ceiling.
  - The orchestrator copied the run files from `modules/hadoop/target/repair-02-runs/` to `logs/repair-02/`. The two copies are identical.
- **Diffs.** The four `diff-*-repair-02.patch` files cover every change since the baseline. A `cmp` of every baseline file outside `modules/core`, `modules/hadoop`, `datasets` and `tests` found no change. The only new files are MatchDecisionWork.json, CollapseSpillSpec.scala and SpilledCollapseSpec.scala.
- **Combined validation** (`logs/repair-02-validation.log`). `sbt check` exit 0: core 149 on Scala 3 and on 2.12, entityResolutionKeys 54, hadoop 184, integrationTests 130. The marker was updated. The manifest is valid, both dataset tests pass, and the `.pyc` check found nothing.
- **Review** (`review-report-3.md`): APPROVE, with 1 MINOR and 5 NIT. The harness marked the reviewer's hand-back as containing an "instruction-shaped pattern (settings-json)". The match is the reviewer's mention of `.claude/settings.local.json.bak`, which is a P4-30 housekeeping item, not an instruction. The orchestrator saved the review verbatim, without the harness's banner line.
- **Not routed.** The orchestrator did not route the MINOR or the NITs, per the work order: stop at the human gate.
