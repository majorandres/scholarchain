STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14, AP7 run 8 (`ap7-tier-small-8`), read-only after-run verification, then update the deployment report.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (whole rewrite with Write; every earlier section kept verbatim)
COMMANDS RUN: `git status --porcelain` (0 lines), `git rev-parse HEAD` (equals 89712b4e3e39...). Read-only `aws emr describe-cluster`, `list-clusters --active`, `list-instances`, `list-steps`. `aws stepfunctions list-state-machines` and `describe-state-machine` (definition summarized, no ARN printed). `aws s3api list-buckets` (names kept in shell variables). `aws s3 ls` and `aws s3 cp ... -` piped to zcat, wc, awk or a Python reader, all with `--profile scholarchain-ro`. Reads of the records in /tmp/claude-1001/phase-14-records (pipeline, deploy and upload records) and of docs/agent-runs/phase-14/cost-log.md and the preflight-10 report. No `scholarchain` profile, no `~/.aws` read, no raw plan .txt read, no shell file writes. One `sleep` chain was blocked by the harness (my mistake); I did not retry that form.
TEST RESULTS: not applicable (no tests run). `scripts/smoke-test.sh` not run (no runtime or service).
VALIDATION RESULTS (AFTER-RUN CHECKS): all 7 PASS.
1. Cluster PASS. `j-00709103MF0AHK3SW79T` is TERMINATED, reason USER_REQUEST. It showed TERMINATING at the first read and TERMINATED on re-read. Created 2026-11-24T23:22:52.6Z, ready 23:27:12.4Z, ended 2026-11-25T00:16:56.7Z (0.901 h from created, 0.829 h from ready). Instances, all m5.xlarge ON_DEMAND (roles inferred from instance count): MASTER 1 (created 23:23:02.6Z, ended 00:15:53.4Z, 0.881 h); CORE 2 (same times, 0.881 h each); TASK 1 from managed scaling (created 23:46:23.7Z, ready 23:48:30.5Z, ended 00:14:21.1Z, 0.466 h). That is 3.11 instance-hours from created (2.89 from ready), so about $0.75 at $0.24 (about $0.69 from ready). `list-clusters --active` returns nothing, so no active EMR cluster remains.
2. Pipeline record and steps PASS. Execution `pipeline-89712b4e3e39-20261124T233146Z`, 23:31:46Z to 00:11:07Z (39 m 21 s), finalState SUCCEEDED, stoppedByScript false. `runIdsFound` holds exactly one ID, `sc-run-v1-9177977c...6f92`. `runIdsWithoutPhase6Manifest` is empty. `graphPrefixes` count is 2: this run's and run 7's `eab9ab34...`. The prefixes are not a problem, since only run 8's ID is in `runIdsFound`. All 12 EMR steps are COMPLETED: j01 through entity-resolution, `spark` 23:48:00.8Z to 00:06:44.9Z (18 m 44 s), and `exports` 00:06:49.9Z to 00:10:06.0Z (3 m 16 s).
3. State machine PASS. 14 states. `EntityResolutionStage` goes to `SparkStage`. `SparkStage` has TimeoutSeconds 9000 and Next `ExportsStage`. `ExportsStage` has TimeoutSeconds 1800 and Next `PipelineSucceeded`. All other task states are 3600.
4. Exports driver stdout PASS. The driver output is in the YARN container of application 0012, not in the step log prefix. It has two lines. The first is `exports: discovered run root s3://<graph>/graph/run=sc-run-v1-9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92`, which names the expected run. The second is `exports of run sc-run:v1:9177977c...6f92: 1043 files, all invariants hold: true, 175207 ms`. stdout has 0 error or warning lines. The driver stderr has 0 ERROR or Exception lines and 41 WARN lines: 38 WindowExec "No Partition Defined for Window operation", plus 1 each of YARN executor request before the AM registered, plan string truncated, and large task binary broadcast. The step-level stderr shows a benign Hadoop OpensslCipher UnsatisfiedLinkError WARN.
5. Spark run manifest PASS. runId `sc-run:v1:9177977c...6f92`, `job8.rounds` 18, 17 `kcore round` lines (rounds 2 to 18, last "round 18: 0 rows changed"; 17 + 1 = 18). `metricVersion` `spark-metrics-v1`, `graphVersion` `spark-graph-v1`, `sparkVersion` `3.5.8-amzn-0`, `commitSha` equals HEAD `89712b4e...e818`. The stdout line "all invariants hold: true" is present, and the manifest's `allInvariantsHold` is true. `timingsMillis` in seconds: job1 102.9, job2 52.7, job3 14.7, job4 195.3, job6 136.0, job7 10.4, job8 124.1, job5 320.9, job9 13.6, job10 23.5, job11 91.5. The sum is 1,085 s.
6. Run root PASS, with two notes.
   - `load-manifest.json` has schemaVersion 2 and the runId equals the run. It has 14 neptune entries, 0 dynamodb, 1024 s3 and 5 s3Vectors, 1043 in all, and every one starts with `export/`. The only non-`export/` path-like field is `phase6Manifest.path`, by design.
   - `load-manifest.phase6.json` exists with schemaVersion 1.
   - `export/export-report.json` has `allInvariantsHold` true and 23 invariant keys, all 0. `export.mentions` is exported 250678, inAssignments 281190, notExportedBecauseTheyAreTheirOwnResearcherVertex 30512, withoutNameKey 0. `export.units.total` is 9550. `export.evidence.files` is 1024. `publishedIn.worksWithVenueIdNotInVenueTable` is 0.
   - Note 1: `notExported` is NOT in `export-report.json` (no such key). It is in `load-manifest.json`, with 3 entries: `HAS_TOPIC` (edge, the run's table has no rows), `Topic` (vertex, the run's table has no rows), `SUPPORTED_BY` (edge, needs TextChunk nodes, which Phase 8 creates; Phase 7 decision L6).
   - Note 2: the 20,356-byte size of `load-manifest.phase6.json` equals run 7's old `load-manifest.json`. I did not compare content.
   - `export/semantic-units/` files and lines: `collaboration-community.jsonl` 719,702 bytes and 500 lines (it exists); `collaboration-path.jsonl` 142,278 bytes, 50 lines; `paper-abstract.jsonl` 4,700,479 bytes, 4000 lines; `researcher-profile.jsonl` 10,399,785 bytes, 4000 lines; `topic-institution-summary.jsonl` 1,605,302 bytes, 1000 lines.
   - `export/neptune/vertices` has 6 files (140,720,757 bytes). `export/neptune/edges` has 8 files (732,903,283 bytes). `export/evidence/coauthor` has 1024 shards (309,050,289 bytes).
   - `export/` has 1,044 objects and 1,200,245,350 bytes in all.
7. Cost PASS (estimates). The run 8 cluster is about $0.75 from created ($0.69 from ready). NAT is about $0.05 per hour and still on. The cost log's $5.6 already includes NAT to about 23:20Z, so after run 8 the total is about $5.6 + $0.75 + $0.05 = about $6.4 of the $9 bound (K25). Billed delta is not measured.
ASSUMPTIONS: Roles are inferred from instance count (2 instances in a group is CORE, 1 from a later start is TASK). The rate of $0.24 per instance-hour is not re-derived. Times are AWS -06:00 converted to UTC by adding 6 hours. The arithmetic was done by hand. I did not review K26 or K27. The plan 11 counts "2 / 1 / 1" come from my preflight-10 report (record line), not from a new read.
RISKS: The 38 WindowExec "No Partition Defined for Window" warnings mean a Window without a partition key moves all its data to one task. It did not fail here, but it could at larger scale, and I did not locate which window. NAT is still running at about $0.05 per hour until a plan removes it. The cluster stayed up about 5.8 minutes after the pipeline ended (human termination). One of my commands printed the logs bucket name, which contains the account number, once in my own tool output, because my `sed` did not match the `s3n://` scheme. Nothing was written to a file and the report carries no bucket name or account number.
MANUAL ACTION REQUIRED: The human runs the loader ECS task with the runtime toggle on (the record's nextStep). Billed cost remains unmeasured.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human reviews this run, then decides the load, embedding and runtime window.

Deployment record: commit 89712b4e3e3998966dddd40e5d2ebcb1e05fe818 (equals HEAD, tree clean); plan `p14-ap7-analytics-on-11` sha256 dbe45dc896dea6114caecf13a0e6d84b8e2653b4ffde8602a55bf6e8ad9c2429 (deploy-record PASS, lastStep done, 2026-11-24T23:22:41Z to 23:27:31Z, images empty, smoke NOT-APPLICABLE); account `<account-id>`; Region us-east-1; environment course.
Revisions and digests: none (all applies were `--no-push`). The spark jar sha256 is 9b1629b3...156f, as in the upload record.
Health and smoke results: smoke not applicable (no service). The pipeline and the exports step are verified above.
Alarms: not re-checked in this run.
Rollback actions: none.

Report edits: status line updated; deployment-record row for commit 89712b4e3e39 added (the old "current HEAD" row left verbatim, with the new row marked as HEAD at run 8); plan row 11 added with a note on rows 6 to 11; new section "Run 8 (ap7-tier-small-8) result"; AP7 run section, rollback line and cost table (new attempt-10 row plus a closing cost paragraph) extended; the "alarms not re-checked" sentence extended. Everything else is unchanged.

---
Orchestrator notes (not part of the agent's report):
- All seven after-run checks pass. K26 and K27 are confirmed live:
  - The exports stage discovered the right run (`exports: discovered run root .../run=sc-run-v1-9177977c...6f92`).
  - It wrote 1043 files in 3 m 16 s, well inside the 1800 s limit, and all invariants hold.
  - `load-manifest.json` at the run root is schema 2, and `load-manifest.phase6.json` is schema 1.
  - `collaboration-community.jsonl` has 500 units.
- `notExported` is in the load manifest, not the export report: `Topic` and `HAS_TOPIC` have no rows, which is
  expected for dblp-only. `SUPPORTED_BY` waits on TextChunk vertices, the optional `load-chunks` step.
  Author mentions: 250,678 exported, 0 without a name.
- **Account number shown in a session tool output (disclosure for the human).** One agent command printed the logs
  bucket name, which contains the account number, in the agent's own tool output, because its masking `sed` missed
  the `s3n://` scheme. It is not in any repository file, report or record. It sits in the subagent's session
  transcript under ~/.claude/projects, which is outside the repository. Disclosed to the human. The orchestrator does
  not read or edit that transcript.
- Carried to the gate (spark-engineer): 38 WindowExec "No Partition Defined for Window operation" warnings in the
  exports driver. Each means a window without a partition key, which pulls its data into one task. They are harmless
  at tier-small but a scale risk for Phase 15. The window was not located.
- The Neptune bulk load will be large for db.t4g.medium: about 140 MB of vertex CSV and 733 MB of edge CSV. Expect
  a load of tens of minutes and the T4g CPU surcharge while it runs. This goes into the loader step's expectations.
- One harness block of a `sleep` chain, which the agent says was its own mistake. It was not retried.
