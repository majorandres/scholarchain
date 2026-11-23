STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 13 wave 3. README reproduction section (tier 1), known limits (tier 2), line 186 nit (tier 3).

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/README.md (Edit only)

COMMANDS RUN:
- `bash scripts/<name>.sh --help` for check, package, plan, deploy, smoke-test, run-bounded-pipeline, run-experiment, archive-evidence, cleanup and rollback. Each printed its header. No script was run in any other form.
- Read-only inspection with ls, grep, sed, test -e. No AWS call, no sbt, no commit.

TEST RESULTS: none run. I touched no sbt-checked path.
VALIDATION RESULTS:
- Contents anchors for sections 8 and 9 were derived from the heading text.
- The section uses code spans, not markdown links. I checked that these referenced paths exist: experiments/scripts/set-approved-commit.sh, experiments/scripts/validate_manifests.py, experiments/manifest.schema.json, infra/terraform/README.md, and the phase-09, phase-10, phase-11 human-gate.md files.
- Grep of README.md finds no 12-digit number and no email address.

ASSUMPTIONS:
- I appended new sections 8 and 9 instead of renumbering the existing sections 5 to 7, so no existing "section N" reference changes. The "5. A bounded reproduction exercise" section gets one pointer sentence to section 8, and section 2 gets one pointer to check.sh. Both avoid duplication.
- The "plan file newer than the record" reading of U4, and the `--no-push` and `--smoke-health-only` flags, are described as the scripts document them. The README says the human confirms them at the gate.
- The Phase 10 limit is cited to phase-10/human-gate.md (HD-m3). I did not open decisions.md for HD-m3. The wording is the work order's.
- The "about 16 to 23 minutes" `sbt check` time comes from orchestrator-notes.md. I did not measure it.

RISKS:
- README section 1 ("Phase status", "Source state", "Phases 8 to 11 ... have not run yet") is stale for phases 08 to 11. I did not rewrite it, because that was outside this work order and I did not read those phases' evidence. I added a staleness notice there and fixed the false "scripts are not present" bullet. The owner should decide whether to refresh the table.
- "Docker not installed in the recorded environment" in sections 2, 6 and 7 may now be out of date, since the orchestrator notes list docker 29.9.2 on the host. I did not change it, because I did not replay `docker --version`.
- Two line-186 cross-references into docs/agents.md ("known limits 8 and 9") depend on ratification of that file.

MANUAL ACTION REQUIRED: none for me. The human decisions stay as the notes list them: the ER heap, the H1 30-minute hold, and the U4 reading with its two flags.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 4 (an agent runs check.sh, package.sh and smoke-test.sh --local; the human runs plan.sh twice), then code-reviewer, who checks that the README commands match the scripts.

## What changed in README.md
- Contents: added 8 and 9.
- Section 1: a staleness notice, and the scripts bullet rewritten. It now lists the ten Phase 13 scripts, says none has run on AWS, and points to section 8.
- Section 2: one sentence naming `scripts/check.sh` as the full non-cloud gate.
- Section 3 catalog: three stale "does not exist yet" or "not present" cells (deploy-engineer, incident-responder, experiment-engineer) now point to the scripts.
- Section 4, line 186 (tier 3): see below.
- Section 5: one pointer sentence to section 8.
- New section 8, "Reproducing the build, deployment and experiments (the scripts)":
  - U11 (no GitHub Actions).
  - A who-runs-what table (U1).
  - The U4 mechanism, stated as the "documented human-approval mechanism", with the refusal list, the two-step deploy, `--no-push`, `--smoke-health-only`, and how an environment change reaches a service.
  - A table of the ten scripts in order (check, package, plan, deploy, smoke-test, run-bounded-pipeline, run-experiment, archive-evidence, cleanup, rollback). Each row has the command, prerequisites, environment variable names, who runs it, and the approval points.
  - The experiments: committed manifests, `approvedCommit` filled with `experiments/scripts/set-approved-commit.sh`, and `--approved-ceiling-usd` required.
  - A pointer to `infra/terraform/README.md` "Phase 14 AP7 command sequence". It is not copied.
- New section 9, "Known limits": the Phase 9 (H16), Phase 10 (m3), Phase 11 (G2, G4) and Phase 13 limits, each with its source. Phase 13 covers H1 (no queue consumer, drain time not measured), the ER heap on the 8 GiB primary node (open human decision), the unverified first run, `retrievalMode`, and the route-group and SQS options.

## Replayed commands
- `bash scripts/{check,package,plan,deploy,smoke-test,run-bounded-pipeline,run-experiment,archive-evidence,cleanup,rollback}.sh --help`: each printed its usage header.
- `test -e` on the referenced paths: all exist.

## Not replayed
- Every script in any non-`--help` form, as U1 and this work order require. Evidence: agent-report-infra-engineer-w2.md and agent-report-infra-engineer-h1h2.md (bash -n, shellcheck and --help only, plus terraform fmt and validate).
- `sbt check`, `.claude/hooks/validate-agent-files.sh` and the hook test runner. I did not run them, and the README cites the existing step-6 replay unchanged.
- Every AWS-facing behavior: nothing ran on AWS in this phase.

## Command lines in the new section, each checked against the `--help` usage line
1. `bash scripts/check.sh [--out-dir DIR]`: matches `scripts/check.sh [--out-dir DIR]`.
2. `bash scripts/package.sh [--allow-dirty] [--out-dir DIR]`: matches `scripts/package.sh [--allow-dirty] [--out-dir DIR]`.
3. `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh [--analytics on|off] [--runtime on|off] [--name NAME] [--out-dir DIR] [--require-clean]`: matches the plan.sh Usage line. The `AWS_PROFILE` requirement comes from its "Required environment".
4. `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record NAME.record --approved-sha256 <hex> [--package-record FILE] [--out-dir DIR] [--smoke-health-only]`, and the `--no-push` form: both match the two Usage lines in the header.
5. `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT [--health-only] [--question TEXT]`, and `AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws URL`: match the two Usage lines. I omitted `--out-dir` from the table rows and cited it in the checked-usage table.
6. `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only`, and `... --profile NAME --slice SLICE [--run-label LABEL] [--package-record FILE] [--timeout-seconds N] [--poll-seconds N] [--stop-on-timeout] [--out-dir DIR]`: match Usage lines 1 and 3. The `--stage-args-dir` form is Usage line 2, listed only in the checked-usage table.
7. `AWS_PROFILE=scholarchain bash scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --approved-ceiling-usd N [--results-dir D] [--upload-s3]`, and `... --check-only`: match the two Usage lines.
8. `AWS_PROFILE=scholarchain-ro bash scripts/archive-evidence.sh --phase NN [--label L] [--records-dir D] [--plans-dir D] [--experiments-dir D] [--include F]... [--cloudwatch --start ISO --end ISO] [--export-dynamodb] [--s3-copy]`: matches the Usage block. The header says `scholarchain-ro` or `scholarchain`.
9. `bash scripts/cleanup.sh --list-only`, `AWS_PROFILE=scholarchain bash scripts/cleanup.sh --yes-destroy-course`, and `--yes-destroy-course --delete-evidence-buckets --archive-location TEXT --archive-manifest FILE`: match the three Usage lines.
10. `AWS_PROFILE=scholarchain bash scripts/rollback.sh --deploy-record FILE [--to before|after] [--out-dir D] [--list]`: matches its Usage line.
11. `experiments/scripts/set-approved-commit.sh COMMIT_SHA`: matches its header Usage line. I read the header, since it is not one of the ten scripts.
12. `python3 -B -I experiments/scripts/validate_manifests.py`: taken from the check.sh header (gate 4).

## Tier-3 outcome
Identified with confidence and fixed. The nit is finding 1 (NIT) of `docs/agent-runs/phase-07/review-report-housekeeping-02-r1.md`, listed in V-H10. README line 186 said "OPEN cases are recorded known limits". The harness's own term is broader ("known-open findings"), so the sentence could become inaccurate. I applied the reviewer's suggested wording with one Edit: "OPEN cases are recorded known-open findings, currently known limits 8 and 9". The rest of the line is unchanged.

## Link check
There are no new markdown links. The only anchors are the two contents entries, and they match the new headings. Every repo path named in section 8 or 9 was confirmed with `test -e`. I ran no separate link checker.
