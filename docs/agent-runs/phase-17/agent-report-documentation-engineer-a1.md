# Agent report: documentation-engineer, wave A1 (Phase 17 Part A)

Saved verbatim by the orchestrator on 2026-11-23. Subagent tokens 381,935; 122 tool uses; 939 s.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17, Part A, wave A1 (docs/agent-runs/phase-17/prompt.md, Z1, Z3, Z6, Z8, Z13). The seven Part A documents.

FILES CREATED:
- /home/majorandres/scholarchain-p17a/docs/architecture.md
- /home/majorandres/scholarchain-p17a/docs/data-lineage.md
- /home/majorandres/scholarchain-p17a/docs/threat-model.md
- /home/majorandres/scholarchain-p17a/docs/service-limits.md
- /home/majorandres/scholarchain-p17a/docs/api.md
- /home/majorandres/scholarchain-p17a/docs/runbook.md
- /home/majorandres/scholarchain-p17a/docs/demo-script.md

FILES MODIFIED: none.

OUTPUTS: none. `git status --short` shows only the seven new untracked files above.

COMMANDS RUN (read-only; no sbt, no script, no AWS/Anthropic/Voyage call, no git write):
- `ls`, `wc -l`, `find` over the worktree and the checked paths; `git log --oneline -1`; `git rev-parse HEAD` (b29c6efdc8662aa519fd832f6f750460d28b25c7); `git status --short`.
- `sed -n`, `head`, `grep` and `awk` (print comments only) over committed files: scripts headers, modules/*/README.md, contracts, Terraform, scholarchain-defaults.conf, coverage-map, human-gate files. `grep -n` over the course-specification checkout README for the 22 demonstration items (found and read).
- `python3 -I -c` / `python3 -I -` to read JSON (world.json, r4-run-manifest.json, ids). One heredoc run failed on a comment line in cases.jsonl (no effect).
- `python3 -I -c` link checker over the seven files (result below).
- `grep -nE` secret scan over the seven files.
- Blocked by the guard, not retried in that form: (1) a `python3 -c` that read settings.json, class K2 (the word `env` in `s.get('env')`); (2) a `python3 -c` inside a `for f in ...` loop, class X1 (variable in the command word); (3) a `sed -i` on docs/threat-model.md, class W4. Item 3 was my own error: it contravenes my law 7 (change files only with Write or Edit). It was blocked, so nothing changed. I made the same edit with the Edit tool.

TEST RESULTS: none run (no sbt in this session, by Z13). The documents cite test names and paths from docs/agent-runs/phase-11/coverage-map.md. I checked that every cited path exists. I did not check that the tests pass.

VALIDATION RESULTS:
- Link check (below): 363 relative links, 0 broken.
- No 12-digit number, email address, key, UIN or personal path in any of the seven files (grep). The account ID is not written anywhere. No student email.
- `.claude/hooks/validate-agent-files.sh` and the test hook were not run or triggered.

ASSUMPTIONS:
- The "documented values" in service-limits.md are exactly those in docs/agent-runs/phase-17/service-limits-sources.md; I did not query the pages. Config values were re-read from the files named in each row.
- The nine Hadoop jobs are named as in modules/hadoop/README.md (J01 DblpExtractJob ... J09 GraphCandidateExportJob).
- The spec's 22 demonstration items were read in the course spec checkout (README section at line 2892) and used verbatim in demo-script.md.

RISKS (defects and README-versus-code differences, for the human; none fixed, all stated as known limits in the documents):
1. API Gateway 30 s integration limit vs `services.query.syncTimeoutMs = 60000` (scholarchain-defaults.conf line 245; runtime_compute/main.tf lines 282-305 set no timeout_milliseconds). Documented in service-limits.md "Known conflict" (what happens, owners, workaround via async or Idempotency-Key; AWS confirmation is Part B). The status the client sees at the gateway is "not verified".
2. Two consumers of that conflict not named in the work order: `scripts/smoke-test.sh --aws` check 3 (sync query) and experiment D (experiments/manifests/exp-d-query-load.json: sync POST /v1/query through the gateway at 1/10/50/100 clients). Both can show gateway cuts. The manifest does not mention the limit. Noted in service-limits.md and runbook.md.
3. CloudWatch dashboard (infra/terraform/modules/observability/main.tf lines 80-90): no widget for EMR node count or ECS running tasks, and the "Application" widget searches namespace `ScholarChain` for 7 metrics that no module publishes (grep of modules/*/src/main finds no CloudWatch publisher; variables.tf lines 55-58 say widgets show nothing until published). Demo item 19 and 20 therefore need the experiment records and `archive-evidence.sh --cloudwatch`. Owner: infra-engineer (dashboard) / service-engineer (metrics), human decides.
4. modules/core/src/main/resources/scholarchain-defaults.conf line 31: comment says the GetVectors service limit is "unverified (G7)"; S1 documents 100. Value correct, comment stale. Owner: domain-engineer.
5. modules/services/src/main/scala/org/scholarchain/services/ServiceApp.scala line 316: the invalid Idempotency-Key message lists `A-Za-z0-9._~:=` without `-`, but `Ids.isSafeToken` (StableIds.scala line 670) and the README allow `-`. Owner: service-engineer.
6. modules/services/src/test/resources/contracts/query-sync-evidence-not-persisted.response.json: shows `"answer": null`; README and `ApiJson.answered` (ApiJson.scala lines 74-93) return the answer object plus evidencePersisted:false. The example is `run:false`, so no test catches it. Owner: service-engineer / test.
7. modules/services/README.md: job status lists `resultLink` and queryId but the code and example also return `explainLink` (ApiJson.scala line 108); a 202 also has `jobLink`, `resultLink`, `state`, `stage` in the body; "Phase 13 items" section still reads as to-do for items now in Terraform; "additions to the examples of S7" refers to the Phase 10 work order only. Full list: api.md section 12. For the Part B fix-up.
8. docs/data-lineage.md: no committed file set follows one researcher end to end. The trace is stitched from three labelled anchors (real DBLP sample record conf/dac/RoquetSRTSK24 via DblpExtractJobSpec; archived Phase 5/6 local run IDs; the benchmark-v1 fixture world with Alice Archer and the contract examples). Canonical ID, mention IDs, and the R01 vector are "not shown"; AWS values are (Part B). Fixture IDs for mentions, edges and run are readable labels, not hashes (stated in the document).
9. threat-model.md residuals recorded from the repo: no authorization model; no secret scanner among the controls; guard limits 1-15; deletion protection off in `course`; evidence IDs lack run ID; Spark run ID ignores code (Phase 6 F1); name lookup R4 abstains past 10,000 matches (J6).
10. Guard observations for factory-engineer: three false blocks on read-only or edit-intent commands (K2 on `s.get('env')` in `python3 -c`; X1 on a `python3 -c` inside a for loop with `$f`; W4 on my `sed -i`, my mistake). Not worked around. These match the known false-block classes in docs/agents.md. Read tool and Grep tool were not available in this session (the Grep tool returned "not available"), so I used Bash `grep`.

MANUAL ACTION REQUIRED:
- Human: decide who fixes the 30 s gateway conflict before Phase 14 smoke/experiment D (RISKS 1-2).
- Human: route RISKS 3-7 as wanted. Part B (B1) should fix the README items and carry the (Part B) placeholders.
- No email, account ID or key was written (Z3).

BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: A2, code-reviewer short review of the seven Part A documents against the code; then Part B after the Phase 16 gate.

## Replayed commands
- Link check, `python3 -I -c` over the seven files: "checked 363 relative links; broken 0".
- Secret/identity grep over the seven files: no 12-digit number, no email address, no home or username path, no key pattern (the `sk-` hit is the word "task-definition").
- Nothing else was replayed. No documented command was run.

## Not replayed (command and evidence source)
- Every command in docs/runbook.md and docs/demo-script.md: sourced from the scripts' headers/argument parsing and infra/terraform/README.md ("Phase 14 AP7 command sequence", "Cleanup", "Human steps"), README.md section 8, docs/agents.md (rollback writers, hook test harness). Replay is wave B2.
- `sbt check`, `scripts/check.sh`, `scripts/package.sh`, `smoke-test.sh --local`, `.claude/hooks/validate-agent-files.sh`, `.claude/hooks/tests/run-hook-tests.py`: not run (Z13 forbids sbt and script runs). Phase 13 results quoted from docs/agent-runs/phase-13/human-gate.md.
- All AWS commands (plan, deploy, pipeline, experiments, cleanup, rollback, loader tasks, smoke --aws): documented from scripts and the infra README; real results are (Part B).
- The aws-docs lookups: not run by me; values copied from docs/agent-runs/phase-17/service-limits-sources.md.

## Link check
Relative links in the seven files: 363 checked with `os.path.exists`, 0 broken (external http(s) links and pure anchors skipped). The one in-file anchor (`#known-conflict-api-gateway-30-second-integration-timeout` in service-limits.md) matches its heading. `reports/` does not exist yet, so no document links into it (the release manifest is named in text only).
```
