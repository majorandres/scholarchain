STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 08 wave 2, rag part (EmbedMain, replay smoke test V10, EmbedMain tests, README, wave-3 commands)

FILES CREATED (absolute):
/home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
/home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/FixtureVectors.scala  (codec of the vectors file, format fixture-vectors@1)
/home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala  (19 tests)
/home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/FixtureReplaySpec.scala  (8 tests; also holds the FixtureReplay harness and TestFiles helpers)
Logs in /home/majorandres/scholarchain/modules/rag/target/: p8-w2-check.log (gate), p8-w2-red-embedmain.log (red run), p8-w2-run1.log, run2.log, run3.log, fmt.log, fmt2.log

FILES MODIFIED:
/home/majorandres/scholarchain/modules/rag/README.md (EmbedMain section, exit codes, wave-3 steps, tests)
/home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/RagTestSupport.scala (added RagTestConfig.defaultDimensionCfg, dimension 1024)
Nothing outside modules/rag and prompts. No storage, core, build or entity-resolution change was needed.

COMMANDS RUN: sbt rag/scalafmt, rag/Test/scalafmt, rag/Test/compile, rag/test (several runs), rag/testOnly (red run), sbt check (final, background, output in p8-w2-check.log); XDG_RUNTIME_DIR=/tmp/claude-1001/x each time. Read-only grep/sed/ls/pgrep, and `tail --pid` to wait for sbt. No network, no AWS, no Voyage or Anthropic call, VOYAGE_API_KEY/ANTHROPIC_API_KEY never read (tests use a fake environment map with a made-up sentinel). No Git writes. No guard block this wave. The vectors file does not exist (ls of the fixture dir: only units.jsonl and expectations.json).

TEST RESULTS:
- sbt check after my last source change: "[success] Total time: 765 s (0:12:45.0), completed Nov 21, 2026, 2:45:40 AM", "Test marker updated after 9 passing test tasks", "sbt exit 0", 0 failures.
- rag: Total 104, Passed 101, Skipped 3, Failed 0 (was 77; +27: EmbedMainSpec 19, FixtureReplaySpec 8; the 3 skipped are the replay tests on the real vectors file, skipped with a message naming the human command). Other totals in the check: 204, 212, 57, 266 (1 ignored), 337, 201, 191, 50 (1 ignored, integrationTests).
- Red run (temporary mutations, all reverted; grep MUTATION in modules/rag/src is empty; the file was reformatted and rag/test re-run green, 104/101/3): modules/rag/target/p8-w2-red-embedmain.log: 20 of 27 new tests fail under the mutations: key check removed, key printed, unit keys printed, placeholders = unfiltered LoadMain.FakeEnv, fake store non-persistent (InMemoryVectorBackend), relative units path not made absolute, exit codes forced to 0, query sent as `document`, overwrite allowed, tokens not counted, and in the harness the sha256 check and the rank check disabled. Not red (no mutation made): "bad arguments exit 2", "record-fixture writes nothing when a call fails", "query with failing service exits 1", "D12 without placeholders is a configuration error".
- One real defect found by the tests and fixed before the gate: upickle writes a Long as a JSON string, so the token counts in the vectors header were strings; now written as numbers (FixtureVectors.toBytes).

VALIDATION RESULTS:
- Second run on the same fake store (fixture units, fake port): 0 embed calls, summary "voyageCalls=0 ... skipped=40 embedded=0 written=0", and the objects/ and vectors/ trees are byte-identical (sha256 of every file) before and after. Only the ledger tables (tables/) get new attempt records.
- No unit text line, vector key, entity ID or sentinel key in any output line; the sentinel is also in no file under the store directory.
- Missing, empty or white-space key: exit 2 for all three commands, before the port factory is called and before anything (even the store directory) is created.
- D12: Placeholders has no SCHOLARCHAIN_EMBEDDING_* entry; configFor(Map.empty, placeholders=true).embedding.modelVersion = voyage-4-lite@1024:float:v1; a run with only the key in the environment stores embeddingModel voyage-4-lite@1024:float:v1 in the vectors; a real SCHOLARCHAIN_EMBEDDING_DIMENSION=8 wins (voyage-4-lite@8:float:v1) and a real bucket variable wins over its placeholder.
- Real r4 sample (212 units, about 40 per file, path file 50, through FakeEmbeddingPort): 0 rejects, exit 0, 5 calls.
- Replay harness (tested now against a file recorded through EmbedMain with a fake port): a retrieving file gives every expected unit rank 1 and no problems; a negated-query file fails all 10 expectations; edited units.jsonl or expectations.json, another model version, a changed text hash and a missing unit are each detected. On the real file (wave 3) the test also pins rendered text hash and template version per unit, so a template change invalidates the recording.

ASSUMPTIONS:
- No --run-id option: the run ID is the first unit's top-level runId (the queue rejects other runs and the templates need a runId anyway, so an override would not help).
- Exit code 3 (rejects only) is mine; the work order asked for non-zero on rejects or failures. 1 = failure, 2 = usage/config/key, 3 = rejects.
- `record-fixture` always uses the placeholder configuration (it touches no store). Without --fake-store, `run` and `query` use AWS adapters (LoadMain.awsEnv plus S3VectorsBackend, AwsErrors.isTransient), untested and never run.
- Voyage response shape is still the unverified summary from wave 1; wave 3 is its first real call. JdkHttpTransport is still not exercised by any test.
- Token and cost figures below are estimates from rendered lengths (chars/4), not measurements.

RISKS:
- Replay expectations may miss the top 3 with real embeddings (hand-written before recording; unchanged since the frozen sha256 values from wave 1). If one fails in wave 3, the expectations must not be edited (the sha256 check would flag it); the orchestrator/human decides.
- File-backed vector index for the 9,550 units is about 100 MB on disk and held in memory per index when used (about 40 MB unboxed); fine for the default sbt heap, but if sbt runs out of memory use `sbt -J-Xmx3g`.
- The vector key has no run ID (H1, held by the orchestrator): a rerun with another run ID on the same index is refused. Local runs use their own directory, so wave 3 is not affected.
- After sbt's unforked run, a non-zero code shows as an sbt error; the last log line "exit code: N" is the code. `tee` hides sbt's own status.
- Under `sbt --client`/an already running sbt server, the environment is the server's, so VOYAGE_API_KEY would not be seen (exit 2 with the message). Use a fresh plain `sbt`.
- Retry-After is not read by the Voyage client (wave 1).

MANUAL ACTION REQUIRED: the human runs wave 3 (below), with VOYAGE_API_KEY set in a plain shell.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 3 (human: record-fixture, then orchestrator `sbt check` with the replay passing; then run twice); wave 4 code-reviewer.

Prompt and schema versions: unchanged from wave 1. Templates researcher-profile@1, collaboration-community@1, paper-abstract@1, collaboration-path@1, topic-institution-summary@1; semantic-context@1 (prompts/schemas/semantic-context.v1.schema.json); model version voyage-4-lite@1024:float:v1 (from core config); new file format fixture-vectors@1 (modules/rag, not a prompt). No runtime LLM prompts yet (Phase 9).

Allowed plan operations: none in this wave (query plans are Phase 9).

Benchmark results: not run against real embeddings (no vectors file; no network allowed). Replay harness and the EmbedMain flow were run against fakes only (numbers above). The real replay runs after wave 3 step 1.

WAVE-3 COMMANDS (plain shell, VOYAGE_API_KEY set, from /home/majorandres/scholarchain):
1. Record the fixture (writes modules/rag/src/test/resources/fixture/vectors.jsonl; refuses to overwrite):
sbt "rag/runMain org.scholarchain.rag.EmbedMain record-fixture"
   Then the orchestrator runs `sbt check`; the three replay tests must pass (not skipped).
2. Run the r4 units twice into one new fake store, output captured (second log must show voyageCalls=0):
sbt "rag/runMain org.scholarchain.rag.EmbedMain run --units modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/semantic-units --fake-store modules/rag/target/w3-store" 2>&1 | tee modules/rag/target/w3-run1.log
sbt "rag/runMain org.scholarchain.rag.EmbedMain run --units modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/semantic-units --fake-store modules/rag/target/w3-store" 2>&1 | tee modules/rag/target/w3-run2.log
(Optional extra for a query check after step 2: sbt "rag/runMain org.scholarchain.rag.EmbedMain query --text 'graph neural network researchers' --index researcher-profile-v1 --top-k 3 --fake-store modules/rag/target/w3-store". Add --progress to `run` for one counts-only line per batch.)
Does sbt runMain forward the environment? Yes: build.sbt has no `run / fork` for rag, so runMain runs unforked in the sbt JVM, which inherits the shell's environment (VOYAGE_API_KEY and any SCHOLARCHAIN_* reach sys.env). Not with `sbt --client` or a running sbt server.
Expected tokens and cost (estimates): record-fixture = 2 calls, about 6,000 to 9,000 tokens. The 9,550 units are about 7.6 to 10.8 million characters, so about 1.9 to 2.7 million tokens at 4 chars/token (up to about 3.6 million at 3 chars/token); V13's 400 tokens/unit (4M) is higher; all under the 5M maxTokensPerRun cap. At $0.02 per million tokens: under about $0.08 total, $0 inside the 200M free tokens. First run about 77 Voyage calls (profiles 32, papers 32, topic/institution 8, communities 4, paths 1); second run 0. Fake store about 100 MB of vectors.

EMBEDMAIN EXIT CODES:
0 done, nothing rejected or failed (run: all units written or skipped).
1 failure: run = embedding/store call failed, consecutive-failure limit or token cap stopped the run (units not reached counted), or ledger/reject-file/manifest problem; record-fixture = embedding call failed, a fixture unit did not render, or the output file exists; query = embedding call failed; any unexpected exception.
2 usage/config/key, before any embedding call: bad argument, invalid configuration, VOYAGE_API_KEY missing/empty/malformed (message names only the variable), unknown index, unreadable units or no runId.
3 run finished with no failure but units were rejected (reused key with other text or model, invalid vector metadata, malformed line, renderer refusal); keys and reasons are in the rejectedVectors file.
main prints "exit code: N" as the last line.

SAMPLE run SUMMARY (fake port, test configuration, fixture units; no text, no key):
embed run summary
runId: sc-run:v1:fixture
units: /home/majorandres/scholarchain/modules/rag/src/test/resources/fixture/units.jsonl
store: file-backed fake
modelVersion: voyage-4-lite@4:float:v1
index collaboration-community-v1: units=6 skipped=0 embedded=6 written=6 rejected=0 notReached=0 tokens=60
index collaboration-path-v1: units=4 skipped=0 embedded=4 written=4 rejected=0 notReached=0 tokens=40
index paper-abstract-v1: units=12 skipped=0 embedded=12 written=12 rejected=0 notReached=0 tokens=120
index researcher-profile-v1: units=12 skipped=0 embedded=12 written=12 rejected=0 notReached=0 tokens=120
index topic-institution-summary-v1: units=6 skipped=0 embedded=6 written=6 rejected=0 notReached=0 tokens=60
total: units=40 skipped=0 embedded=40 written=40 rejected=0 notReached=0 tokens=400
voyageCalls=5 retries=0 failures=0 batches=5 tokens=400
elapsedSeconds=0.331 unitsPerSecond=120.7 tokensPerSecond=1206.7
stopReason: none
rejectedVectors: none
chunkManifest: s3://test-graph-bucket/graph/run=sc-run-v1-fixture/embedding/set=df633ec299e4ae81/embedding-load-manifest.json
problems: none
result: OK (exit 0)
(Second run on the same store, from the test: "total: units=40 skipped=40 embedded=0 written=0 rejected=0 notReached=0 tokens=0" and "voyageCalls=0 retries=0 failures=0 batches=5 tokens=0".)

Verification rules / abstention / known failure modes: unchanged from wave 1 (semantic context never shows text whose sha256 differs from textHash; Voyage answers checked for count, index, dimension and usage; no unit text or key in any failure, log or summary). Claim verification and abstention are Phase 9.
