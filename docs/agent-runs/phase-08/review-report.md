STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: docs/agent-runs/phase-08/review-prompt.md (Phase 8 wave 4: read-only review of the whole Phase 8 change against HEAD 67439fc)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. I read the logs myself.
- `logs/w4-check.log` ends with "Test marker updated after 9 passing test tasks" (line 4411) and `[success] Total time: 811 s ... 10:39:06 AM` (line 4412).
- The rag line is `Passed: Total 104, Failed 0, Errors 0, Passed 104`, with no skips (lines 1924 and 4141). The log has no `==> s` lines. FixtureReplaySpec reports "0 failed, 0 ignored, 8 total" (lines 167 and 3992).
- The replay ranks are q01=2 and every other query =1, so every expected key is in the top 3 (line 46).
- `logs/w2-check.log` has the 3 `==> s` replay skips (lines 171 to 173 and 2373 to 2375) and `Passed 101, Skipped 3` (lines 1933 and 4147).
VALIDATION RESULTS:
- Fixture evidence. Line 1 of `modules/rag/src/test/resources/fixture/vectors.jsonl` has unitsSha256 dcff6bc7…1bde3, expectationsSha256 a464e79a…fb682, 40 units, 10 queries and totalTokens 5872. Both hashes match `fixture-frozen-w1/SHA256SUMS`. The replay test that compares the recorded hashes with the live files passed in w4. So frozen copy, recorded header and live files agree.
- Expectations before recording. The timestamps (01:33 for units and expectations, 10:09 for vectors) come from the orchestrator and I did not observe them. They are consistent with `record-fixture` refusing to overwrite (CREATE_NEW, and the existence check comes before any call). `FixtureReplay.check` reports a problem when the units sha, expectations sha, model version, dimension, a text hash or the key set differs, and the harness tests cover each case.
- Wave 3 logs. In `w3-run1.log`: 9,550 written, 77 calls, 2,964,658 tokens, 0 rejected. In `w3-run2.log`: 9,550 skipped, `voyageCalls=0`, tokens 0, `batches=77`. Both runs point at the same chunk set `9d27965edeb6e2c8`, so the second run wrote no new chunk files.
- Key handling. `VOYAGE_API_KEY` is read only in `EmbedMain.scala` (`KeyVariable`). It is removed from the map that `ConfigLoader` sees and is checked before any port or store is made. It goes only into the Authorization header (`Voyage.scala:158`), and exception text is scrubbed. The Voyage client keeps no response or request body in failures and does not log. No test reads the real environment variable.
- No AWS or Voyage call in `sbt check`. Every `EmbedMainSpec` run or query that gets past argument checks uses `--fake-store`. The rest exit at argument or key checks before `storesFor`. The port is always a fake.
- Templates. Every number goes through `fmt` and comes from the unit (its `fields`, or the `pathLength` filter for paths). Lists are sorted in one total order. The disclaimer naming `<runId>` is a required second line. No model or clock call.
- Skip and refusal. Same `textHash` and model is skipped with no port call. Other text or another model is rejected, with no replace path. Refusals are checked again at put. Resume and the token cap are tested (`EmbeddingQueueSpec.scala:212` to `276`).
- Ownership. Every path in the four patches is inside its author's fence: `modules/core/**` (domain-engineer), `modules/storage/**` (storage-engineer), `modules/rag/**` and `prompts/schemas/**` (rag-engineer). The session's git status lists no tracked change under `modules/entity-resolution/**`, `build.sbt` or `project/**`. Its untracked list was truncated, so I could not check for new untracked files there.
- `core` 2.12 subset. The change uses only case classes, a companion object, `val`/`def` and string concatenation. No enums, givens, extension methods or braceless syntax.
ASSUMPTIONS: The patches are the exact change (the work order says they are current except `vectors.jsonl`). File timestamps and the orchestrator's re-hash after wave 3 are taken as reported.
RISKS: Finding 1 matters most for the Phase 14 AWS ingestion, where IAM for PutVectors is still unchecked (S2, V-H5). The token cap can overshoot by up to `maxConcurrency` calls; that is recorded as S1.
MANUAL ACTION REQUIRED: none from the reviewer. The orchestrator routes the findings below.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: storage-engineer fixes finding 1, with a test that fails without the fix, then `sbt check`, then a re-review of that change.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | `modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala:608` (`res.rejected.foreach(r => reject(...))`); the catch at :611 to :614 never runs for backend errors; with `Vectors.scala:331-341` | A vector store whose `putVectors` fails on every batch: the test's `FailingPut` (`EmbeddingQueueSpec.scala:352-355`), or, on AWS, an S3 Vectors AccessDenied or throttling after retries. | See below the table. | storage-engineer (failure classification in the queue); rag-engineer aligns the exit-code docs after the fix | Read `BackedVectorStore.put` (per-batch `catch NonFatal` adds to `rejected`, never throws), `EmbeddingQueue.commit` :532, `EmbedOutcome.ok`, and `EmbedMain.runUnits` exit mapping. The test at `EmbeddingQueueSpec.scala:351`, named "...counted as a failure", asserts `failures == 0` at :361. |
| 2 | MINOR | `EmbeddingQueue.scala:95` (`maxConsecutiveFailures: Int = 3`); stale docs at `EmbeddingQueue.scala:89`, `modules/storage/README.md:237` and `:264` ("no config key exists for it") | Any future production caller (for example a Phase 13 or 14 job) that builds `EmbedOptions(runId, uri)` without the argument. | That run stops after 3 failures whatever `embedding.maxConsecutiveFailures` says. This is a hardcoded threshold, against the CLAUDE.md invariant. Today the only production caller, `EmbedMain.scala:340`, passes the config value, so there is no live effect. The queue already holds `cfg`, so the value can come from `cfg.embedding.maxConsecutiveFailures`, or the default can be removed. The README text has been wrong since r1. | storage-engineer | Grep: the only production use is EmbedMain, which passes the config value. The literal default and the stale README lines are present. |
| 3 | MINOR | `EmbeddingQueue.scala:413` (`batches += jobs.size`); `modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala:377` and `:380`; `modules/rag/README.md:247-258` | Run 2 (`w3-run2.log:18-19`): `voyageCalls=0 ... batches=77`, `unitsPerSecond=1918.7`. | See below the table. | rag-engineer (summary labels and README); storage-engineer (ledger call count) | Counted by hand: ceil(4000/128)×2 + ceil(1000/128) + ceil(500/128) + ceil(50/128) = 32+32+8+4+1 = 77, which matches run 2. Stage naming read in `startStage`. |
| 4 | MINOR | `modules/rag/src/main/scala/org/scholarchain/rag/Voyage.scala:221-247`, against the comment at `EmbeddingQueue.scala:475` | A 2xx Voyage answer that is billed but unusable: wrong embedding length, bad index or wrong count. | `parse` throws `PermanentAttempt` before reading `usage`, and `EmbeddingFailure` has no tokens field. Those billed tokens are therefore counted neither toward `maxTokensPerRun` nor in the ledger or summary. The queue comment ("billed tokens count toward the cap even when the answer is unusable") only holds for the queue's own count and model checks, which the Voyage port always runs first. Cost is under-reported, bounded by `maxConsecutiveFailures` calls. | rag-engineer (with storage-engineer if `EmbeddingFailure` gains a tokens field) | Read `once` and `parse`; `handleResult` adds tokens only on `Right`. |
| 5 | MINOR | `modules/rag/src/test/scala/org/scholarchain/rag/FixtureReplaySpec.scala:129` (`assume(Files.exists(...))`); `FixtureSpec.scala` sha test (checks only length 64) | `vectors.jsonl` is moved or deleted (or not packaged on another checkout). | The 3 V10 replay tests become skips and `sbt check` stays green. The spec gate "Retrieval smoke tests pass" then silently stops being enforced, which is exactly what V-H3 required not to happen. Now that the file exists, a missing file should fail the test. The FixtureSpec sha test would pass on any edited fixture. | rag-engineer | Read the test. In w2 the same harness produced 3 skips with exit 0. |
| 6 | MINOR | `modules/rag/README.md:104` | none (documentation) | It says each run "needs its own indexes or keys (held for the human as H1)". V-H1 has settled this: exactly one run is embedded per set of indexes, keys unchanged, and replacing the indexes is human-gated. The README contradicts the ratified decision. | rag-engineer | Grep, compared with `decisions.md` V-H1. |

Finding 1, impact:
- The queue counts each unit as rejected, not as a failure. The batch is recorded SUCCEEDED with `failures=0` and `written=0`, `EmbedOutcome.ok` is true, and `EmbedMain` exits 3 ("REJECTS"), not 1.
- This contradicts the documented contract:
  - `EmbedMain.scala:63`, and `modules/rag/README.md:270`, say exit 1 when "an embedding or store call failed";
  - the storage README says `failures` counts "vector writes that threw";
  - the spec says "Record failures ... in RunLedger".
- `consecutiveFailures` is never incremented, so a persistent put failure does not stop the run. Every batch is still embedded, so the tokens are paid (about 2.96M for the r4 set). Every text object is still written to the rag bucket, and no vector is stored.
- On a real Phase 14 run (IAM for PutVectors is still unchecked, S2), this shows up as "REJECTS", with SUCCEEDED batches and the full token spend.

Finding 3, impact:
- What `batches` counts: input batches. A batch is a group of up to `embedding.batchSize` units of one index, and every batch is counted, including those fully skipped. It is not Voyage calls.
- What the ledger holds on a fully skipped run: one `embed#<index>#<batchNo>#attempt2` record per batch, SUCCEEDED, with `units=skipped=N` and `embedded=tokens=0`; and `embed#run#attempt2` with `batches=77`, `skipped=9550`, `tokens=0`. Those values are correct.
- Why it is ambiguous:
  - `batches` is not defined in the README;
  - it is printed next to `voyageCalls` and equals it on run 1 only by coincidence;
  - the RunLedger holds no embedding-call count at all, so calls cannot be recovered from the ledger;
  - `unitsPerSecond` counts skipped units, so run 2's 1918.7 is skip throughput, not embedding throughput.
- What the report should use: throughput and cost from run 1 (`voyageCalls=77`, 2,964,658 tokens, 159.1 units/s), not from run 2.
- Remedy: rename the field or define it in the README, add an embedding-call count to `EmbedCounts` and the ledger, and label the run-2 rate as skip throughput.

Item 7 (O2) judgment: finding 2. Its form violates the "no hardcoded thresholds" invariant, but it has no effect today, so it is MINOR.

Checked and found no problem (no finding):
- Spec gate:
  - a key cannot silently point to different text: rejected before embedding and again at put;
  - the model version is stored in `embeddingModel` and in the ledger;
  - text can be fetched through `textS3Uri`, and its sha256 equals `textHash` (tested);
  - the replay passed in w4;
  - the semantic-context header says counts are not evidence.
- D12: run 1 stored `voyage-4-lite@1024:float:v1`.
- Endpoint, timeout, model and dimension come from configuration.
- V-H2: `maxChars` is applied as the total budget of one context.

FINDINGS BY OWNER
storage-engineer: 1, 2, 3 (ledger call count), 4 (only if the `EmbeddingFailure` type changes)
rag-engineer: 1 (exit-code docs, after storage's fix), 3 (summary labels and README), 4, 5, 6
domain-engineer: none
build-engineer: none
