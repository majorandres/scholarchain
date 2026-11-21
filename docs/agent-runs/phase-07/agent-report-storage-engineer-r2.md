STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 7 repair 01, wave R2. `LoadMain plan`, then `load --fake` twice on the r4 export, into the new directory modules/storage/target/w3-fake-r1. Local only.
FILES CREATED: none in the source tree. Run outputs, all under /home/majorandres/scholarchain/modules/storage/target/: r2-plan.log, r2-load-1.log, r2-load-2.log, r2-plan.time, r2-load-1.time, r2-load-2.time, r2-fake-before.txt, r2-fake-after.txt, and the fake store w3-fake-r1/. The old w3-fake was not touched.
FILES MODIFIED: none. I changed no source and did not run `sbt check`.
COMMANDS RUN:
- `plan --manifest <r4 load-manifest.json>`. The 17 FakeEnv placeholder values were set inline, and a plain `sbt storage/runMain` was used.
- `load --manifest <same> --stores s3,dynamodb,neptune --fake /home/majorandres/scholarchain/modules/storage/target/w3-fake-r1`, run twice.
- `find ... -printf '%p %s %T+\n' | sort` for the before and after listings, then `cmp`.
- read-only grep, ls and wc on the outputs.
- My first plan attempt was blocked by the guard (W4: a relative write target in a multi-line command). I reran it with absolute literal paths and got no further block.

TEST RESULTS: not applicable (no `sbt check` per the work order).

VALIDATION RESULTS:
Times (wall clock, -06:00):
- plan: 22:49:44 to 22:50:10 (sbt reported 14 s).
- load 1: 22:50:15 to 22:51:26 (67 s), exit 0.
- load 2: 22:51:32 to 22:52:41 (64 s), exit 0.

Plan (r2-plan.log):
- "files checked: 1051 of 1051, problems 0". This is the invariant check, and it passed.
- The ER run ID check matched ("equals DatasetSnapshot.erRunId").
- S3: 1024 evidence objects, 638,929,525 bytes.
- ArtifactRegistry: 1052 items.
- EntityLinkCache: 1,069,310 items.
- Neptune vertices: AuthorMention 837066, DatasetSnapshot 1, Institution 34676, Researcher 241088, Topic 1728, Venue 654, Work 101964.
- Neptune edges: AFFILIATED_WITH 280736, AUTHORED 575629, COAUTHORED_WITH 2600504, DERIVED_FROM 101964, HAS_TOPIC 227637, PUBLISHED_IN 101964, RESOLVES_TO 837066.
- These are the same counts as wave 3.

Load 1 (r2-load-1.log):
- "load#s3#evidence: LOADED conflicts=0 skipped=0 written=1024"
- "load#dynamodb#artifacts: LOADED conflicts=0 unchanged=0 written=1052"
- "load#dynamodb#entity-links: LOADED assignments=1069310 rejected=0 rejectsListed=0 rejectsOmitted=0 written=1069310"
- "verification: counts 14/14 equal, edges sampled 200, checked 200, failures 0 (seed 8870942519448445908)"
- "load#neptune#vertices: LOADED - load fake-load-1 totalRecords=1217177"
- "load#neptune#edges: LOADED - load fake-load-2 totalRecords=4725500"
- "load#neptune#verify: LOADED edgesChecked=200 edgesSampled=200 failures=0 labelsChecked=14"
- Files on disk: ArtifactRegistry.jsonl has 1052 lines and EntityLinkCache.jsonl has 1,069,310 lines.

Load 2 (r2-load-2.log):
- Every one of the 6 stages printed "SKIPPED - already SUCCEEDED in the RunLedger".
- Nothing was written, so 0 new items.

cmp (r2-fake-before.txt against r2-fake-after.txt, 2056 files each, with names, sizes and mtimes):
- `cmp` printed nothing and exited 0, so the two listings are identical.
- This compares names, sizes and mtimes only, not file contents.

New checks:
- Loader manifest: it exists at /home/majorandres/scholarchain/modules/storage/target/w3-fake-r1/objects/fake-graph/graph/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/loader-run-manifest.json (182,424 bytes). The plan log also names it.
- No `run-manifest.json` was written by the loader. `find w3-fake-r1 -name 'run-manifest*'` returned nothing.
- Rejects: `find w3-fake-r1 -name 'rejected-entity-links*'` found 0 files, and the load log shows rejected=0.
- Stray-file check: passed on both Neptune prefixes, but only indirectly.
  - The code (`LoadService.strayFiles`, LoadService.scala:737) refuses before `runJob` on any extra, missing or size-different file.
  - Both jobs ran. graph/jobs.jsonl has fake-load-1 (vertices) and fake-load-2 (edges), and the stage lines say LOADED, not Refused.
  - The loader prints no explicit "stray check passed" line, so there is no line to quote.
- RunLedger `loadMainId`: tables/RunLedger.jsonl has 16 lines.
  - 14 carry `a#loadMainId`, for example "a#loadMainId":{"S":"4e9e6194-ae66-4b30-a259-16460277fa1a"}.
  - The 14 are RUNNING and SUCCEEDED pairs for the six load stages plus `load#run`.
  - The other 2 lines are the EntityLinkCache `er-run` pair, keyed `run_id=table#EntityLinkCache` with `a#er_run_id`.
  - Those two lines carry no loadMainId, which looks by design, since that record is per table and not per load run. Please confirm.

ASSUMPTIONS:
- The FakeEnv placeholders name nothing real.
- The `cmp` comparison covers metadata only (name, size, mtime).

RISKS:
- `plan` still needs the SCHOLARCHAIN_* environment (G11 defers that fix).
- There is no explicit log line for the stray-file check, so the pass is shown indirectly.
- The `er-run` ledger records have no loadMainId, as noted above.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: R3 (the orchestrator runs `sbt check`, then code-reviewer re-reviews).

Store schemas and keys (unchanged this wave; observed in the fake tables):
- RunLedger: partition key `run_id`, sort key `stage`.
- EntityLinkCache: 1,069,310 items. Keys were not re-read this wave.
- ArtifactRegistry: `artifact_id` is the relative path, `version` is the run ID. Partition and sort key naming was not re-read this wave.
- S3 objects: graph/run=<runId>/export/evidence/coauthor/... plus graph/run=<runId>/loader-run-manifest.json, in bucket fake-graph.

Idempotency and retry: the second load skipped all 6 stages through the RunLedger. No retries occurred in these runs.

Service limits: none recorded. Anything about real AWS limits is unverified.

Human-run AWS commands: none. These runs used fakes only.
