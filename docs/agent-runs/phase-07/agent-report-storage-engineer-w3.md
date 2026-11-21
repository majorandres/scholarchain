STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 7 wave 3: `LoadMain plan` and two `load --fake` runs on the r4 export, local only. All three succeeded. I changed no source, so I did not run `sbt check`.

FILES CREATED: none in the repo. Logs and artifacts under /home/majorandres/scholarchain/modules/storage/target/:
- Logs: w3-plan.log, w3-load-1.log, w3-load-2.log.
- Start-time files: w3-plan.time, w3-load-1.time, w3-load-2.time.
- File listings: w3-fake-before.txt, w3-fake-after.txt.
- Fake stores: w3-fake/ (1.6 GB).
FILES MODIFIED: none.

COMMANDS RUN (all with `XDG_RUNTIME_DIR=/tmp/claude-1001/x`, `sbt -batch -J-Xmx4g`):
- `plan --manifest <r4 load-manifest.json>`, run twice (see the config finding below).
- `load --manifest <same> --stores s3,dynamodb,neptune --fake /home/majorandres/scholarchain/modules/storage/target/w3-fake`, run twice. The default sample of 200 was used.
- Read-only: `df`, `find`, `cmp`, `wc`, `cut`, `grep`.
- No aws command, no AWS write, no Neptune load, no vector write, no Voyage or Anthropic call. Nothing is left running.
- One of my own grep commands was blocked by the guard (class X1, the `\${` text in the pattern). I did not retry it and used a simpler `grep -F` instead.

TEST RESULTS: no unit tests were run (no source change).

VALIDATION RESULTS

Times (wall clock, -06:00):

| Run | Start | End | Elapsed |
|---|---|---|---|
| plan (successful run) | 19:16:50 | 19:17:15 | about 25 s (sbt reported 20 s) |
| load 1 | 19:17:18 | 19:18:24 | 66 s (sbt: 60 s) |
| load 2 | 19:18:27 | 19:19:42 | 75 s (sbt: 66 s) |

Start times come from the .time files. End times are from the `date` I printed after each run.

Config finding on `plan`. The first plan run, with no environment variables set, was refused with "No configuration setting found for key 'storage.region'". `plan` rejects `--fake`, so `LoadMain.configFor` does not apply the `FakeEnv` placeholders to it, and it needs the full `SCHOLARCHAIN_*` environment even though it touches no AWS. I reran it with the 17 `FakeEnv` placeholder values set inline (`fake-region-1`, `fake-graph`, and so on). It then worked. That log is the one in w3-plan.log. This is a usability gap, not a data defect. I left it unfixed because you asked for no source change unless a run fails on a defect. If you want it fixed, `plan` should fall back to `FakeEnv` the way `--fake` does.

Plan result:
- Manifest OK for run `sc-run:v1:08187dc4...718231`. 1,051 of 1,051 files checked, 0 problems.
- S3: 1,024 evidence objects, 638,929,525 bytes.
- ArtifactRegistry: 1,052 items (1,051 files plus load-manifest.json).
- EntityLinkCache: 1,069,310 items.
- The ER run ID `sc-run:v1:f0c9d0c8...070364` equals `DatasetSnapshot.erRunId`. The plan prints "equals DatasetSnapshot.erRunId", so the ER run-ID check matched.
- The plan's Neptune row counts per label equal the expected counts exactly.
- Vector units for Phase 8: researcher-profile 4000, collaboration-community 500, paper-abstract 4000, collaboration-path 50, topic-institution-summary 1000.

Load 1 (exit 0, all stages LOADED):

| Stage | Result |
|---|---|
| `load#s3#evidence` | written 1,024; conflicts 0; skipped 0 |
| `load#dynamodb#artifacts` | written 1,052; conflicts 0; unchanged 0 |
| `load#dynamodb#entity-links` | assignments 1,069,310; rejected 0; written 1,069,310 |
| `load#neptune#vertices` | fake-load-1, totalRecords 1,217,177 |
| `load#neptune#edges` | fake-load-2, totalRecords 4,725,500 |
| `load#neptune#verify` | labelsChecked 14; edgesSampled 200; edgesChecked 200; failures 0 |

- Neptune vertices: the expected per-label counts all matched. Researcher 241,088; Work 101,964; Venue 654; Institution 34,676; Topic 1,728; AuthorMention 837,066; DatasetSnapshot 1. Their sum is 1,217,177.
- Neptune edges: the expected per-label counts all matched. AUTHORED 575,629; COAUTHORED_WITH 2,600,504; PUBLISHED_IN 101,964; AFFILIATED_WITH 280,736; HAS_TOPIC 227,637; RESOLVES_TO 837,066; DERIVED_FROM 101,964. Their sum is 4,725,500, which equals the 4.73 M manifest total (the work order's "about 5.5 M" is superseded).
- Verification: "counts 14/14 equal". 200 of 200 sampled COAUTHORED_WITH edges passed the edge, endpoint, window, count, inline-prefix, pointer and AUTHORED-edge checks. Seed 8870942519448445908.
- Rejects: 0 entity-link rejects, so there is no `rejected-entity-links.jsonl`. 0 S3 conflicts. 0 Neptune parse or insert errors.
- Fake-store contents: `ArtifactRegistry.jsonl` 1,052 lines; `EntityLinkCache.jsonl` 1,069,310 lines (1.0 GB); `graph/jobs.jsonl` 2 lines; QuerySession and EvidenceBundle empty; 1,024 evidence shards under `objects/fake-graph/graph/run=.../export/evidence/coauthor/`.
- RunLedger holds 7 stage items (evidence, artifacts, entity-links, vertices, edges, verify, `load#run` with stagesLoaded=6, failed=0, skipped=0) plus the ER guard item `run_id=table#EntityLinkCache`, `stage=er-run`, `er_run_id=sc-run:v1:f0c9d0c8...070364`. The file has 16 lines because it is append-only: each item has a RUNNING line and a final line.

Load 2 (exit 0, every stage SKIPPED):
- All six stages print "SKIPPED - already SUCCEEDED in the RunLedger". No `load#run` item was written, and no new ledger stage appeared.
- Evidence of 0 new items: I listed every file under w3-fake (2,056 files, with name, size and mtime) before and after load 2, and `cmp` reported IDENTICAL.
- The line counts after load 2 equal those after load 1: ArtifactRegistry 1,052, EntityLinkCache 1,069,310, RunLedger 16, jobs.jsonl 2.
- No file was touched, so no S3 object, table item or graph job was written.

ASSUMPTIONS:
- Placeholder `SCHOLARCHAIN_*` values for the plan run are the same as `LoadMain.FakeEnv`. They name nothing real.
- "Second load" means the same arguments run again against the same fake directory.

RISKS:
1. EntityLinkCache count differs from the pasted expectation. Plan and load both give 1,069,310 items, with 0 rejects, against the 888,493 assignment lines in the wave-2 report. I did not investigate it. The loader read every assignment line without rejection, so 888,493 was probably the earlier estimate (for example, 837,066 mentions plus other entity kinds); I have not shown that. The orchestrator or entity-resolution-engineer should confirm the expected figure. ER output counts are theirs, and I did not touch modules/entity-resolution.
2. The first Neptune load and the `;` in a plain String edge column are still unverified against real Neptune (wave-2 risk 1). The fake graph does not test the Neptune loader's real CSV dialect. The same applies to the other unverified items listed in the wave-2 report.
3. The fake is memory- and disk-light here: both loads fit in `-Xmx4g`, and the fake directory is 1.6 GB. Real Neptune and DynamoDB timings will differ.

MANUAL ACTION REQUIRED: none for this wave. The real AWS commands (wave-2 report, "Human-run AWS commands") are unchanged and remain BLOCKED-ON human.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 4 (orchestrator runs `sbt check` and code-reviewer on the whole Phase 7 change). Decide whether `plan` should use `FakeEnv` (a small storage change, which I can make) and confirm the 1,069,310 versus 888,493 EntityLinkCache figure.

Store schemas and keys: unchanged from the wave-2 report. DynamoDB keys: RunLedger `run_id`/`stage`; EntityLinkCache `mention_key`; ArtifactRegistry `artifact_id`/`version` with GSI `by-run`. Counts above are per store and per label.

Idempotency and retry: confirmed on r4. A repeat load writes nothing, because the ledger marks each stage SUCCEEDED and it is skipped. Retry settings are as in the wave-2 report, and no retry fired because everything ran on local fakes.

Service limits: no new ones. The limits in the wave-2 report stand. The values it marked unverified remain unverified, and none were exercised by this local run.

Human-run AWS commands: unchanged from the wave-2 report (items 1 to 3 there). None were run by me.
