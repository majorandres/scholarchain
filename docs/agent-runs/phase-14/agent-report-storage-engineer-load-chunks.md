STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 14 read-only question: is `load-chunks` required after the K1 `EmbedMain run`? Source-only answer, no file changed, no sbt, no AWS.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only `grep`, `sed -n` and `cat` over modules/storage, modules/rag, modules/services, scripts/smoke-test.sh, infra/terraform/modules/{runtime_compute,iam}, modules/storage/README.md. One Read of LoadMain.scala. Two Grep-tool calls failed because the tool is unavailable here, and I redid them with the Bash `grep`. No guard block occurred.
TEST RESULTS: not run (read-only order)
VALIDATION RESULTS: answers below come from source only. I did not run anything, so I did not observe the behavior.
ASSUMPTIONS: "the runtime" means the modules/rag and modules/services main sources as they stand. `TextChunks` and `EmbeddingQueue` live in modules/storage, not modules/rag. `EmbedMain` (modules/rag) is a thin CLI over `storage.EmbeddingQueue`.
RISKS: see "Risks" under Answers.
MANUAL ACTION REQUIRED: none for the question. `load-chunks` is optional for the smoke test. The human decides whether to run it (see answer 2).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator hands the answer to infra-engineer, and the human decides whether AP7 includes `plan-chunks` and `load-chunks`.

## Answers

### 1. What each command writes
`EmbedMain run` has no TextChunk or Neptune write path of its own. It calls `EmbeddingQueue` (modules/storage/.../EmbeddingQueue.scala), and `EmbedMain` prints the summary (`chunkManifest:` at EmbedMain.scala:422). It writes:
- **S3 Vectors vectors:** `vectors.put(job.index, records, None)` (EmbeddingQueue.scala:678).
- **Long text to ordinary S3:** `objects.putIfAbsent(...)` at EmbeddingQueue.scala:640 and :716. The key comes from `textKey` (:576), and the S3 pointer goes into the vector metadata (:448).
- **A reject file** (`writeRejects`, :774).
- **RunLedger records.** The RunLedger is the DynamoDB table `storage.runLedgerTable` (`ledger.start/finish`, :281 and :299). These are the only DynamoDB rows `run` writes. It writes no EntityLinkCache, ArtifactRegistry or other rows.
- **The TextChunk and SUPPORTED_BY CSV files and `embedding-load-manifest.json` in the graph bucket.** `TextChunks.write(...)` is at EmbeddingQueue.scala:782 and runs when `writeChunkManifest` is true, which is the default (:119-123). The paths are `graph/run=<id>/embedding/set=<16hex>/neptune/vertices/TextChunk.csv`, `neptune/edges/SUPPORTED_BY.csv` (absent if no chunk has support) and `embedding-load-manifest.json` (TextChunks.scala:57, :212-213; README.md:365-367). `set` is a content hash, so a repeat writes nothing new.
- **It writes nothing to Neptune.**

`LoadMain load-chunks` (LoadMain.scala:135-145, `LoadService.loadChunks` at LoadService.scala:349) writes to Neptune and to the RunLedger:
- **Neptune `TextChunk` vertices and `SUPPORTED_BY` edges:** a vertices job, then an edges job, from the CSV files under `neptune/vertices/` and `neptune/edges/` (:384-415, :456-463). The graph sees these as extra vertices and edges loaded after the export.
- **RunLedger stages** (DynamoDB): `load#chunks#<set>#vertices`, `#edges`, `#verify` and `#run` (LoadService.scala:40-45, :512-520).
- **Verification:** the TextChunk and SUPPORTED_BY counts in the graph must be at least the manifest's rows (:498-520).
- **It never changes Spark's `load-manifest.json` or its files** (:342-348).
- **It does not write S3 Vectors, S3 text or other DynamoDB tables.**

### 2. Is `load-chunks` required for retrieval or the smoke test?
It is not required.
- **The runtime never reads these labels.** `grep TextChunk|SUPPORTED_BY` over modules/rag/src/main and modules/services/src/main finds nothing. Backends.scala only wires the embedder and a `VectorValidator` (Backends.scala:158-185).
- **The graph reader skips TextChunk.** CypherGraphReader.scala:388-389 says "a TextChunk or an unlabelled row is no node". GraphPages.scala:86 says "`TextChunk` is not a graph API node". Graph.scala:26-34 says TextChunk and SUPPORTED_BY are written only by the Phase 8 embedding run, and are added to the label allowlist for counting only.
- **Semantic retrieval needs only S3 Vectors plus the S3 text.** That is what `EmbedMain run` writes. `load-chunks` adds a graph-side link from a vector key (which is the TextChunk vertex ID) to its supporting Researcher, Work, Topic or Institution vertices. It is for provenance and graph traversal, not for retrieval.
- **The smoke test (`scripts/smoke-test.sh --aws`) does not need it.** The checks are healthz, readyz, a sync `POST /v1/query` that needs 200 with at least one VERIFIED claim citing evidence, evidence by ID, idempotency replay and invalid JSON (smoke-test.sh:19-27, :160-221). None mentions a chunk, a vector or TextChunk. Whether check 3 passes depends on the deterministic graph and metric facts loaded by `load`, plus the model call and claim verification. I did not trace whether those need the vectors, so I can't say whether `EmbedMain run` is needed either. It is not needed because of `load-chunks`.
- **Risks:** skipping `load-chunks` leaves no TextChunk vertices or SUPPORTED_BY edges in Neptune, so no tool or check that expects them would find them. Nothing in rag or services expects them today. Any gate that asks for "the graph holds TextChunk and SUPPORTED_BY counts" needs `load-chunks`. That is a phase-08 D10 deliverable, not a runtime need.

### 3. Preconditions, order, mechanism, idempotency, exit codes
- **`load` first: yes, enforced.** The guard (LoadService.scala:419-441) requires `runner.guard(runId)` to pass, meaning the graph holds a DatasetSnapshot of this run and no other. Otherwise it records a FAILED guard stage and refuses with "load the run's export first". The guard only runs when a stage still needs loading (`needsLoad`, :418-419). Vertex IDs referenced by `supportIds` must already be in the graph, or the edges job fails (`failOnError`; README.md:388-390).
- **`EmbedMain run` before `load-chunks`: yes.** The manifest and CSV files must exist. Missing or changed files give Refused "N files differ from the manifest" (:357-368).
- **`plan-chunks` before `load-chunks`: not enforced, but advisable.** `load-chunks` re-runs the same file check itself (:353 and :357-368). `plan-chunks` (:316-340) validates the manifest, rows, bytes and sha256, prints the plan, and writes nothing. It opens no store when the manifest is local. For an `s3://` manifest it uses the S3 object store and needs the full `SCHOLARCHAIN_*` environment (LoadMain.scala:133, :211-216). It returns 0 if the files match and 2 if not (LoadMain.scala:134).
- **Mechanism:** a Neptune bulk-load job, not openCypher. `awsEnv` builds `NeptuneBulkLoader` with `neptuneLoadRoleArn` (LoadMain.scala:271-275). `loadChunks` runs `runner.runJob(..., StartLoaderJob)` for vertices, then edges (LoadService.scala:406). It needs `SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN` and Neptune reaching the graph bucket. This is the same bulk-load path and role as the export load. The only openCypher use is the verification counts, through the reader (`env.graphReader.countByLabel`).
- **Idempotency:** the ledger stage name includes the set ID, and a SUCCEEDED stage is Skipped ("already SUCCEEDED in the RunLedger", :390-396). Vertex and edge IDs are stable, so overlapping sets are safe and the verification is "at least". Failed stages need `--reload`, which uses `#attemptN` stage names. `--reload` is refused while the earlier attempt's Neptune load may still be running. A RUNNING earlier stage with no recorded load ID needs `--confirm-no-neptune-job` (NeptuneLoading.scala:137-159).
- **Exit codes** (LoadMain.scala:38 doc; code at :134-145 and :177-199): 0 is ok or nothing to do. 1 is a stage failed or was refused, or a non-fatal exception ("failed: ..."). 2 is a usage error, an invalid or malformed manifest (`MalformedItem`), a bad number, or `plan-chunks` finding file problems. `loadChunks(...).exitCode` is nonzero if any stage is Failed or Refused. I did not read `LoadOutcome.exitCode` itself. The 0/1 split for `load-chunks` is inferred from the LoadMain doc and the `load` path.
- **Option rules:** `plan-chunks` takes only `--manifest` and `--fake`. `load-chunks` takes `--manifest`, `--fake`, `--reload` and `--confirm-no-neptune-job` (LoadMain.scala:120-124). The `--confirm-no-neptune-job` flag is accepted for `load-chunks` and `load` only.

### 4. Exact commands
The `loader` container is defined as `main_class = "org.scholarchain.storage.LoadMain"`, `is_service = false`, run on demand with a command override (infra/terraform/modules/runtime_compute/variables.tf:163-169). The entry point is `java_command + main_class` (main.tf:50). So the override is only the arguments. With `$CM` as the chunk manifest URI (`s3://<graph>/graph/run=<id>/embedding/set=<16hex>/embedding-load-manifest.json`):

```text
container: loader
plan-chunks  command: ["plan-chunks","--manifest","<CM>"]
load-chunks  command: ["load-chunks","--manifest","<CM>"]
retry after a FAILED stage:  ["load-chunks","--manifest","<CM>","--reload"]
 (add "--confirm-no-neptune-job" only when a RUNNING stage recorded no load ID and the human has checked the Neptune loader)
```

For `ecs run-task` the container override is `{"containerOverrides":[{"name":"loader","command":["plan-chunks","--manifest","<CM>"]}]}`. Do not set `entryPoint`. If the task definition's container name is not `loader`, use the actual name. I did not check the container name in the task definition.

## Store schemas and keys
- Stage keys in the RunLedger: partition = run ID, sort = stage name. The DynamoDB key attribute names are not shown in the files I read, so I give them by role only.
- Chunk stage names: `load#chunks#<set>#{vertices|edges|verify|run}` (LoadService.scala:40-45). `<set>` is the 16-hex content hash.
- The vector key is the TextChunk vertex ID. Vector metadata holds compact fields and S3 pointers (EmbeddingQueue.scala:448).

## Idempotency and retry
- `EmbedMain run` is idempotent through `putIfAbsent` for text, vector lookups before put, and a content-hash set directory. A reused key with different text is rejected, and that gives exit 3.
- `load-chunks` is idempotent through ledger stages that are Skipped once SUCCEEDED, through stable vertex and edge IDs, and through the stray-file check before each load job.
- Retry policy: `RetryPolicy(cfg.storage.retry)`. I did not read the numeric values.

## Service limits
None needed for this answer. Nothing was recorded from documentation, so all limits are unverified.

## Human-run AWS commands
This answer needs none. The bounded AWS write steps are the human's under decision F. They are `LoadMain load` (already in AP7), `EmbedMain run` (it needs the embedding secret `VOYAGE_API_KEY` and its AWS writes), and, if wanted, `plan-chunks` then `load-chunks` as the container overrides in answer 4.

## Observations for infra-engineer
- In `runtime_compute/variables.tf`, the `worker` service has `entry_point = ["sh","-c"]` and a sleep command (lines ~158-161), with "no queue consumer exists". No `EmbedMain` main class is configured. The "EmbedMain worker task" therefore needs its own entry point and command override, or its own task definition. This is outside my ownership and unverified beyond those lines.
- The IAM `loader` policy lists `s3vectors:PutVectors`, `GetVectors`, `QueryVectors` and `GetIndex` (iam/main.tf, around :390). I did not check the `worker` role.

---
Orchestrator notes (not part of the agent's report):
- The first observation for infra-engineer is wrong. The orchestrator read infra/terraform/modules/runtime_compute/variables.tf:132-170 and found:
  - The lines the agent cited (about 158-161) belong to `worker-service`, the queue-scaled placeholder service that
    runs `sh -c ... sleep 1800`.
  - The separate `worker` task definition (:135-142) has `main_class = "org.scholarchain.rag.EmbedMain"`, injects
    `VOYAGE_API_KEY`, and is run as a one-off with a command override.
  - So infra-engineer's embedding command (container `worker`, `["run","--units",...]`) stands. No infra change is
    needed.
- The answer: `load-chunks` is not needed for retrieval or for the smoke test. It adds the TextChunk vertices and
  SUPPORTED_BY edges in Neptune, which is graph-side provenance (a phase-08 D10 deliverable). It runs as a Neptune
  bulk load after the graph `load` and after `EmbedMain run`. Presented to the human as an optional step, cents of
  Neptune time.
- Whether `EmbedMain run` itself is needed for smoke check 3 was not traced. The K1 embedding is in the work order
  anyway.
