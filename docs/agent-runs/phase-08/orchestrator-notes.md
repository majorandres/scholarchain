# Phase 08 — orchestrator notes

Recorded by the orchestrator (main session), overnight run of 2026-11-20/21 (`overnight-prompt.md`). These notes record routing and reconciliation. They do not change `prompt.md`.

## Preconditions

- HEAD `67439fc` (phase-07 accepted at `38937aa` plus the human's commit-hash record). `git status --short` at start: only `docs/agent-runs/phase-07/housekeeping-prompt.md`, `docs/agent-runs/phase-08/` and `docs/agent-runs/phase-09/` untracked.
- No sbt or java process running at start. Host: 15 GiB RAM, 14 available.
- `modules/rag` has no source tree (only `target/`). `prompts/` does not exist.
- Input units (Phase 7 r4 export, the accepted tier-main run): `modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/semantic-units/`, five files, 9,550 units: researcher-profile 4,000, paper-abstract 4,000, topic-institution-summary 1,000, collaboration-community 500, collaboration-path 50 (only the benchmark pairs exist, as Phase 7 recorded).

## Diff baseline

- Pre-phase snapshot: 2026-11-20T23:40 -06:00, HEAD `67439fc`, in this session's scratchpad (`pre/snapshot.tar`). Rule: `git ls-files -co --exclude-standard -- modules/storage modules/rag modules/core prompts build.sbt project`, minus `target/`; 103 files.
- Guard refusal of mine: the first snapshot command used a `$S` variable in write targets and was blocked as W4 (documented false block). Rerun with literal paths, as the guard's known-limits list says.

## Reconciliation (overnight order, step 1)

Read: `phase-07/decisions.md` (G1 to G18), `phase-07/human-gate.md`, `modules/storage/README.md`, and the accepted code in `modules/storage` and `modules/core`. Where `prompt.md` differs from the accepted code, the accepted code wins. None of the differences below changes a decision in `prompt.md`, so the run goes on.

| # | `prompt.md` says | Accepted code | Disposition |
|---|---|---|---|
| D1 | V8: Voyage retries "up to `retry.maxAttempts`" | The only retry keys are `storage.retry.{maxAttempts, baseDelayMs, maxDelayMs}` (`RetryPolicy`, `Retry.scala`) | The Voyage client uses `storage.retry.*` through the existing `RetryPolicy`. No new retry key. |
| D2 | V4 step 3: "Ask `VectorStore` for the existing keys (`GetVectors`)" before embedding | The `VectorStore` port has only `put` and `query`. `getVectors` is on the low-level `VectorIndexBackend`; `BackedVectorStore.put` reads existing keys only after the embedding exists. | storage-engineer adds a read method to the `VectorStore` port, implemented once in `BackedVectorStore` over `backend.getVectors`, batched by `storage.batch.getVectors`, with the same retry. The queue calls it before Voyage. The put-time check stays as the second line of defence. |
| D3 | V5: `templateVersion` stored in vector metadata | `VectorMetadata.FilterableKeys` has no `templateVersion`, so the validator rejects it as unknown. The deployed indexes' non-filterable keys are exactly `textS3Uri` and `textHash` (Terraform, checked by `S3VectorsBackend.preflight`). | `templateVersion` is added as a filterable text key (storage). Making it non-filterable would need a Terraform change; it is not needed. |
| D4 | V12: `embedding.modelId = "voyage-4-lite"`, `dimension = 1024` as defaults | Today both have no default (required from `SCHOLARCHAIN_EMBEDDING_MODEL_ID` / `_DIMENSION`); the defaults file header says so | The prompt's explicit decision: domain-engineer adds both defaults, keeps both environment overrides, and updates the header comment. |
| D5 | V8: the key comes only from `VOYAGE_API_KEY` at runtime | `embedding.voyageSecretId` is required when `embedding.provider = voyage` (existing validation, for AWS) | Kept as is. Local `EmbedMain` runs supply a placeholder secret ID the way `LoadMain.FakeEnv` does. The secret ID is a name, never the key. |
| D6 | V8: "the provider stays a configuration value (`embedding.provider`)" | `embedding.provider` exists, enum `bedrock` / `voyage`, default `voyage` | No change. |
| D7 | V1: "the semantic-unit JSONL", `--units <uri>` | Spark writes five files, `export/semantic-units/<documentType>.jsonl`; storage parses them with `SemanticUnit.parse` | `EmbedMain run --units` accepts the `semantic-units/` directory (and a single file). Reuse `SemanticUnit.parse`. |
| D8 | V7: "Phase 7 L9 refuses a reused key with different text" | `BackedVectorStore.put`: "key reused with different text" or "key reused with a different embedding model", unless `replace` carries a reason | Matches. |
| D9 | V4: text objects in the rag bucket | `ObjectPurpose.SemanticContext` = prefix `semantic-context` in `storage.buckets.rag`; keys `<prefix>/run=<runId>/<relative>` via `ObjectKeys.runKey`; create-only `putIfAbsent` | Text objects use that purpose. A 412 with the same sha256 is Skipped, a different one is a Conflict. |
| D10 | V9: "adds it to the run's load manifest. The Phase 7 loader loads it." | The run's `load-manifest.json` is Spark's output (spark-engineer, immutable raw output). `LoadManifestCheck` requires `schemaVersion 2`, files under `export/`, and before each `StartLoaderJob` the files under the prefix must equal the manifest's files. | storage-engineer must not edit Spark's manifest or any file Spark wrote. It writes the TextChunk and SUPPORTED_BY CSV with its own versioned manifest for the embedding run, and extends its own loader (Phase 7 code, its own path) to load it as separate ledger stages. It reports the design. |
| D11 | V4: `stage = embed#<index>#<batchNo>` | `RunLedger.start(runId, stage, attributes)` / `finish(..., counts, error, attributes)`; `a#` and `c#` attributes | Matches. |
| D13 | V14: `EmbedMain run ... --fake-store <dir>` "against the file-backed fake store"; a second run makes 0 Voyage calls | Storage has `FileObjectStore` and `FileBackedItemTable` (ledger), but the only vector fake is `InMemoryVectorBackend`, which does not persist | storage-engineer adds a file-backed `VectorIndexBackend` fake (wave 1), so the second run can see the first run's vectors. |
| D12 | (local runs) | `LoadMain.FakeEnv` sets `SCHOLARCHAIN_EMBEDDING_MODEL_ID = fake-embedding-model` | `EmbedMain`'s local placeholder environment must not set the embedding model ID or dimension, or the real run would store a false model version. |

## Waves

### Wave 0

- domain-engineer launched at about 23:45 -06:00 (V12 keys, D4, D5).
- domain-engineer: COMPLETE (`agent-report-domain-engineer-w0.md`, verbatim). New keys and validations as V12; `EmbeddingConfig.modelVersion` gives `voyage-4-lite@1024:float:v1`; `rag.semanticContext.maxChars` default 12000 (PROVISIONAL, read as the total budget of one context). Red run `logs/w0-red.log` (2 of 8 failing under mutation).
  - Its two guard blocks (a python heredoc edit, W4; a relative redirect after `cd`) were followed by the guard's own stated action (Edit tool; absolute paths). Not a workaround of a block's intent. Recorded.
  - It needed `XDG_RUNTIME_DIR=/tmp/claude-1001/x` for the sbt launcher (AccessDenied on `/run/user/1001`). Passed on to later agents.
- **Wave-0 gate:** `logs/w0-check.log` (from `modules/core/target/p8-w0-check.log`), `[success]` 744 s, completed 00:08:12 -06:00, totals 200, 212, 57, 217 (1 ignored), 333, 201, 191, 0 failures, "Test marker updated after 9 passing test tasks". Orchestrator check: no sbt process left, no checked file newer than the log. Accepted.
- V11 vs `maxChars`: V11 says each entry's text is truncated to a budget; core reads `maxChars` as the context total. rag-engineer is told to apply it as the total budget, split across entries, and to say so in its report. Minor; no decision changes.

### Wave 1

- Routing choice for wave 1: `prompt.md` allows wave 1 in parallel, but the overnight rule is one sbt process at a time, and rag-engineer's Voyage client implements storage-engineer's new `EmbeddingPort`. So wave 1 runs storage-engineer first, then rag-engineer, each with its own work order and report. The wave-1 gate is the last `sbt check` after both.
- storage-engineer launched at about 00:12 -06:00.
- storage-engineer: COMPLETE (`agent-report-storage-engineer-w1.md`, verbatim). `EmbeddingPort`, `VectorStore.getMetadata` (D2), `templateVersion` (D3), `SemanticUnitRecord` with `fields`, `EmbeddingQueue`, `FileVectorBackend` (D13), TextChunk/SUPPORTED_BY CSV with its own `embedding-load-manifest.json` under `graph/run=<id>/embedding/set=<hex>/` and `LoadMain plan-chunks|load-chunks` (D10; Spark's manifest untouched). Storage 266 tests (+49). Red runs `logs/w1-red-queue.log` (10 of 31) and `logs/w1-red-chunks-files.log` (11). One W4 guard block (a `$XDG_RUNTIME_DIR` target), rerun with the literal path.
  - Its `sbt check` (`logs/w1-storage-check.log`): `[success]` 756 s, completed 00:54:55, totals 200, 212, 266 (1 ignored), 57, 333, 201, 191, 50 (1 ignored), 0 failures, marker updated. Orchestrator check: no sbt left, nothing newer, no `MUTATION` left in `src`. This is an intermediate check; the wave-1 gate is after rag-engineer.
- **Held for the human (H1): vector keys across runs.** The accepted Phase 7 key is `<documentType>:<entityId>:<window>`, with no run ID. V3 has three AWS runs (small, 10k, 50k) embed their own units, and V5 puts the run ID into every profile's text. So on the same five indexes, the second run's vector for an entity the first run also had is refused ("key reused with different text"), never overwritten. Nothing tonight is affected (local runs use separate fake directories). Before Phase 14 the human chooses: the run ID in the key (a storage change, with the key length limit checked), indexes per run (Terraform), or clearing the indexes between runs (destructive, human-run). This is a conflict between V3 and the accepted L9 key, so it is not decided here.
- Hardcoding check before rag-engineer: the Voyage endpoint (V8 fixes the URL), the HTTP request timeout, and the queue's `maxConsecutiveFailures` (storage default 3, no key) would be hardcoded values (CLAUDE.md: no hardcoded endpoints or thresholds). Routed to domain-engineer as a small repair (r1) before rag-engineer: `embedding.voyageEndpoint`, `embedding.requestTimeoutSeconds`, `embedding.maxConsecutiveFailures`.
- domain-engineer r1: COMPLETE (`agent-report-domain-engineer-r1.md`, verbatim). Three keys with defaults (endpoint as V8, 60 s PROVISIONAL, 3), env overrides, validation; EmbeddingConfigSpec 12 (+4). Red: compile failure (`logs/r1-core-red.log`). Its `sbt check` (`logs/r1-core-check.log`): final `[success]` 775 s, completed 01:23:45, totals 50 (1 ignored), 204, 212, 57, 266 (1 ignored), 337, 201, 191, 0 failures, marker updated. Orchestrator check: nothing newer, no sbt left. One X1 guard block on its own `bash -c` wait loop; it polled with plain commands instead.
  - `maxConsecutiveFailures` reaches the queue without a storage change: `EmbedMain` passes `cfg.embedding.maxConsecutiveFailures` into `EmbedOptions`. The default argument `3` in `EmbedOptions` remains; recorded as a nit for the review.
- rag-engineer launched at about 01:30 -06:00.
- rag-engineer: COMPLETE (`agent-report-rag-engineer-w1.md`, verbatim). Templates `<type>@1` ×5, chunker, `VoyageEmbeddingPort` (HTTP faked), `SemanticContextBuilder` (`semantic-context@1`, schema `prompts/schemas/semantic-context.v1.schema.json`), 40 fixture units and 10 hand-written expectations. rag 77 tests. All 9,550 r4 units render with 0 `Left`. Red runs `logs/w1-red-templates.log` (13) and `logs/w1-red-voyage-context-chunks.log` (16). One K1 guard block (relative glob in a `cd` path), rerun with the literal path.
- **Fixture evidence (V10, expectations before recording).** Files written 2026-11-21 01:33:42 (`units.jsonl`) and 01:33:49 (`expectations.json`) -06:00, before any vectors file exists and before wave 3. Orchestrator `sha256sum`: `units.jsonl` dcff6bc79dde8bb81084bc10095a305d0fae3a70524b21a5f15a6b8089e1bde3, `expectations.json` a464e79a4ee2238866943ba23ceab2c6126e820deedc9afc3c822963800fb682 (equal to the agent's). Frozen copies with `SHA256SUMS` in `fixture-frozen-w1/`.
- **Wave-1 gate:** rag-engineer's `sbt check` (`logs/w1-check.log`), `[success]` 774 s, completed 02:08:14 -06:00, after every wave-1 source edit (storage, core r1, rag). Totals 204, 212, 266 (1 ignored), 77, 57, 337, 201, 191, 50 (1 ignored), 0 failures, "Test marker updated after 9 passing test tasks". Orchestrator check: no sbt left, nothing newer, no `MUTATION` left. Accepted.

### Wave 2

- rag-engineer launched at about 02:12 -06:00.
- rag-engineer: COMPLETE (`agent-report-rag-engineer-w2.md`, verbatim). `EmbedMain` (`record-fixture`, `run`, `query`), `FixtureVectors` (`fixture-vectors@1`), `EmbedMainSpec` 19, `FixtureReplaySpec` 8 (3 replay tests skipped until the vectors file exists, with a message naming the human command). Exit codes 0 / 1 failure / 2 usage-config-key / 3 rejects. Red run `logs/w2-red-embedmain.log` (20 of 27). No guard block.
  - Orchestrator spot check: `VOYAGE_API_KEY` is read only in `EmbedMain` (`KeyVariable`); the Voyage client takes the key as a constructor argument; tests use a sentinel map. The fixture directory holds only `units.jsonl` and `expectations.json`, with the frozen sha256 values unchanged.
- **Wave-2 gate:** `logs/w2-check.log`, final `[success]` 765 s, completed 02:45:40 -06:00, totals 50 (1 ignored), 204, 57, 212, 104 (3 skipped), 266 (1 ignored), 337, 191, 201, 0 failures, "Test marker updated after 9 passing test tasks". Orchestrator check: no sbt left, nothing newer, no `MUTATION` left. Accepted.
- Diffs against the pre-phase snapshot: `diff-core.patch`, `diff-storage.patch`, `diff-rag.patch`, `diff-prompts.patch`. `build.sbt` and `project/` are unchanged.

### Stop before wave 3

Wave 3 needs the human's `VOYAGE_API_KEY` (overnight order step 3). The exact commands are in `agent-report-rag-engineer-w2.md` and are repeated in the morning report. Phase 8 is idle from here; side wave E (housekeeping) runs next.

## Side wave E (phase-07 `housekeeping-prompt.md`), run while Phase 8 is idle

Evidence goes under `docs/agent-runs/phase-07/`, next to the work order.

- Order: dataset-engineer first, then factory-engineer, so no other agent ran while the live guard was being edited.
- dataset-engineer (E3): COMPLETE (`phase-07/agent-report-dataset-engineer-housekeeping.md`, verbatim). Four schema notes gained a "Schema version" section; `validate_manifest.py` OK; 35 lines added (`phase-07/diff-housekeeping-datasets.patch`).
- Hook-test baseline by the orchestrator before the guard change: 519 of 519 (`phase-07/logs/housekeeping-hook-tests-before.txt`).
- factory-engineer (E1, E2): COMPLETE (`phase-07/agent-report-factory-engineer-housekeeping.md`, verbatim except two long diff blocks replaced by a pointer to `phase-07/diff-housekeeping-factory.patch`, the exact `git diff`). DT deny table with 10 rows, checked first; `GITHUB_MCP_AUTHORIZATION` added to K2; `.mcp.json` header is `${GITHUB_MCP_AUTHORIZATION}`; `docs/agents.md` updated. Four guard blocks of its own, each handled with the guard's stated alternative. The harness flagged its hand-back for `settings.json`/permission text: that text is the agent's recommendation to the human (open questions 1 and 2). No settings change was made.
  - Orchestrator rerun: 633 of 633 (`phase-07/logs/housekeeping-hook-tests-after.txt`), `validate-agent-files.sh` OK, the first 538 lines of `cases.jsonl` byte-identical to the pre-change copy, `jq . .mcp.json` OK.
  - The guard change is live in this session (hooks are read at each call). It is PROPOSED until the human ratifies it and restarts. Rollback: the four files are tracked and were clean at HEAD.
- code-reviewer: **APPROVE** (`phase-07/review-report-housekeeping.md`, verbatim). Findings: 2 minor, 2 nit, all factory-engineer, all for a follow-up; plus item 7 (pre-existing, high severity): `git.exe`, `aws.exe` and `python -m awscli` pass every guard rule except the new DT rows, and `aws.exe` may use the Windows-side AWS profile. Per the standing rule (APPROVE with minor and nit findings only), recorded and not repaired tonight.

## Morning report

See `morning-report.md`.

## Repair round 01 (`repair-01-prompt.md`)

### R1 (storage-engineer), recorded on resume

- storage-engineer R1: COMPLETE (`agent-report-storage-engineer-r1.md`, verbatim). Its `sbt check` (`logs/r1-storage-check.log`): final `[success]` 812 s, completed 12:10:23 -06:00, "Test marker updated after 9 passing test tasks", 0 failures. Red runs `logs/red-r1-storage-vector-failed-list.log` (4 fail) and `logs/red-r1-storage-queue-failures.log` (4 fail).
- A laptop restart interrupted the session after R1. Resumed in a new orchestrator session the same day.
- Resume checks (orchestrator, 2026-11-21 afternoon):
  - `git status --short` matches the pre-restart state. No checked file (modules, prompts, tests, project, build.sbt, .scalafmt.conf, excluding `target/`) is newer than the R1 report (12:11). Under `modules/rag` and `prompts`, the only file newer than 03:00 is the human's wave-3 fixture `vectors.jsonl` (10:09). So there are no partial rag edits.
  - The three R1 logs were already in `logs/`. `cmp` shows each is byte-identical to its source in `modules/storage/target/`.
  - Guard blocks of mine: a combined `ls` that named the test marker was refused as M1 (the same lexical false block recorded at wave 4), rerun without the marker path; the marker was not read, written or touched. A heredoc append to these notes was refused as X1 (heredoc bodies are read as commands, a documented false block); done with the Edit tool instead.
- Diff baseline: the overnight pre-phase snapshot in the old session's scratchpad did not survive the restart. The pre-repair tree was rebuilt in this session's scratchpad from the HEAD versions of the tracked files plus `diff-storage.patch`, `diff-rag.patch` and `diff-prompts.patch` (the wave-2 state; no source changed between wave 2 and R1). Check: the rebuilt `modules/storage` differs from the current tree in exactly the 7 files R1 reports, and `prompts/` is identical. `diff-r1-storage.patch` (7 files) is against that tree.

### R2 (rag-engineer)

- rag-engineer launched with the R2 items, the R1 hand-over notes, and the rules: fixture files unchanged, red runs under `modules/rag/target/red-r1-rag-*.log`, a full `sbt check` to `modules/rag/target/r1-rag-check.log`, and any storage change that finding 4 needs returned as BLOCKED-ON storage-engineer.
- The human stopped that run by accident during its final `sbt check`. It wrote no report, and the stopped agent could not be resumed. Its state when stopped:
  - rag edits were on disk, the last at 12:26:33;
  - three red logs were in `modules/rag/target/`;
  - `r1-rag-check.log` had been cut off with no final line;
  - no sbt process was left;
  - the fixture sha256 values and mtimes were unchanged.
- After the human said the stop was an accident, a fresh rag-engineer was launched. It is to verify and finish R2 from the files on disk, confirm or redo the red runs, rerun `sbt check`, and report.
- rag-engineer R2: COMPLETE (`agent-report-rag-engineer-r1.md`, verbatim). Finding 4 was fixed inside rag only, so no storage change was needed. The client carries `BilledTokens`, the unusable tokens count toward a client-side cap, and the summary prints `unusableTokens` and `billedTokens`. Its own risk: the RunLedger `tokens` leaves out unusable tokens. Red runs: `logs/red-r1-rag-unusable-tokens.log` (2 of 19), `logs/red-r1-rag-summary-usage.log` (3 of 22) and `logs/red-r1-rag-replay-and-sha.log` (2 of 16). Its `sbt check` (`logs/r1-rag-check.log`): final `[success]` 787 s, completed 13:16:06, "Test marker updated after 9 passing test tasks", 0 `==> X` and 0 `==> s`. rag 112 passed.
  - Orchestrator checks:
    - no sbt left;
    - no checked file is newer than the log;
    - the fixture sha256 values and mtimes are unchanged;
    - `prompts/` is unchanged.
  - `diff-r1-rag.patch` covers 7 files and is against the rebuilt pre-repair tree. It excludes `vectors.jsonl`, which the human's wave-3 recording added after that tree.
  - Guard block of mine: a `sed 's/.*…'` in a listing pipe was refused as K1 (the documented `.*` path-segment false block). I reran it with `grep -o` instead.
- The human later resumed the same rag-engineer from its transcript view. No checked source file changed after its report, as checked before and after the gate.

### R3 (gate)

- `sbt check` by the orchestrator, `logs/phase-08-validation-r1.log` (full output plus the exit line):
  - final `[success]` 812 s, completed 2026-11-21 13:45:37;
  - "Test marker updated after 9 passing test tasks", `exit=0`;
  - 0 `==> X` and 0 `==> s`;
  - totals 204, 212, 270 (1 ignored), 112 (rag, 0 skipped), 57, 337, 191, 201, 50 (1 ignored).
- After the run: no checked source is newer than the R2 report, no sbt process is left, and the fixture sha256 values are unchanged.
- code-reviewer launched with `review-prompt-2.md`. Its verdict is to be saved verbatim as `review-report-2.md`.
- code-reviewer: **APPROVE** (`review-report-2.md`, verbatim).
  - Original findings: 1, 2, 3, 5 and 6 CLOSED. Finding 4 is closed for the cap and the printed cost, but its ledger record is still open.
  - New findings: 4 MINOR and 2 NIT.
    1. Failed units are also counted in `rejected` and the reject file, and the docs contradict each other on this (storage).
    2. The `rateMeans` label is wrong for partial or all-failed runs (rag).
    3. The unusable billed tokens are not in the RunLedger. A token-cap refusal is counted as a call and as a failed embedding (storage, then rag).
    4. Inside a concurrency group, an embedding or lookup failure streak can be reset out of batch order. With `maxConcurrency = 2`, interleaved failures may never stop the run. The persistent-put-failure case (V-H13) still stops (storage).
    5. NIT: the rag report's provenance of one red run is wrong. That run was a label-mutation run; the tests would also fail on the old code.
    6. NIT: stale doc and test-name text.
- Orchestrator spot checks:
  - Finding 4: `EmbeddingQueue.scala:465-469` runs every `handleResult` before any `commit`, and the reset is at :552. Confirmed.
  - Finding 5: `logs/red-r1-rag-summary-usage.log` contains the mutated labels (`batchesXMeans`, `rateXMeans`, `exitXcodes`; 7 matches). Confirmed.
- Standing rule (APPROVE with MINOR and NIT only): stop at the human gate. Nothing is repaired in this round, and nothing is committed.
