STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 10 wave 1b (R-4): the audit stage writes the bundle's evidence items; forwarding wrappers in rag tests; file-backed item-key test. This report also covers the resume request.

Resume: after the session exit I checked that my changes were intact. `git status` and a grep showed `writeAll` in Audit.scala, `itemsWrite` in Runtime.scala, and the test files as I left them. No sbt JVM was running. I saw no edits in my files that were not mine. Other rag files show as modified in `git status` (AskMain, Assets, Llm, Planner and others). I did not touch them, and they were already uncommitted in the starting git status. I reran the full `sbt check` once, with no timeout wrapper.

FILES CREATED:
- modules/rag/src/test/scala/org/scholarchain/rag/AuditItemsSpec.scala

FILES MODIFIED:
- modules/rag/src/main/scala/org/scholarchain/rag/Audit.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeTestSupport.scala
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeSpec.scala

OUTPUTS (not part of the change):
- modules/rag/target/p10-w1b-rag-red.log (red run)
- modules/rag/target/p10-w1b-rag-iter1.log, p10-w1b-rag-iter2.log, p10-w1b-rag-iter3.log (iteration runs)
- modules/rag/target/p10-w1b-rag-check.log (final full check)
- modules/rag/target/p10-w1b-shas-before.txt (hashes taken before my changes)
- The interrupted check log was overwritten, not kept as `p10-w1b-rag-check-interrupted.log`. It was 199 KB and I did not copy it, because I may not copy files through the shell.

COMMANDS RUN:
- `sbt -batch "rag/testOnly org.scholarchain.rag.AuditItemsSpec"` for the red run.
- `rag/scalafmtAll`, `rag/Test/scalafmt` and `rag/testOnly` for three iterations.
- The first `sbt -batch check` (interrupted by the session exit), then a second `sbt -batch check` that finished with exit 0.
- Read-only `git status`, `git diff --stat`, `grep`, `pgrep`, `ps` and `sha256sum`. No AWS, Anthropic or Voyage call. Files were changed only with Edit and Write.

TEST RESULTS:
- Red run: the new AuditItemsSpec ran 8 tests, 6 failed and 2 passed. The 2 that passed were the byte-identical-audit test and the file-backed table test, which call storage directly and so did not need the audit change. I had added a stub `itemsWrite = None` field first so the tests compile and fail on behaviour.
- After the change: AuditItemsSpec passed 8 of 8, and RuntimeSpec passed (35 of 36 in the earlier iteration before I fixed one test input).
- Final `sbt check`, exit 0. The log ends `[info] Test marker updated after 9 passing test tasks` and `[success] Total time: 819 s`, with 0 `[error]` lines. Per test task:
  - core 343
  - entityResolutionKeys 57
  - entityResolution 212
  - storage 372 (1 ignored)
  - rag 430 (422 before this wave, +8 from AuditItemsSpec)
  - further rag-related tasks 482, 291 and 201
  - integrationTests 50 (1 ignored)
  - Every task shows 0 failed and 0 errors.
- Replay figures: the model-layer replay ran inside the green rag tests. I did not extract its Phase 9 figures from the log, so I cannot quote them. All tests passed, and `recording-v1.jsonl` is unchanged.

VALIDATION RESULTS:
- The sha256 of `recording-v1.jsonl`, `benchmark-v1.jsonl` and `world.json` is the same before and after (diff against `p10-w1b-shas-before.txt`):
  - recording-v1.jsonl 94a30fde...3a39
  - benchmark-v1.jsonl 248e35fc...8d34
  - world.json d7593aef...c841
- Prompts and schemas were not touched. The runtime sha256 values were recorded at the start (answer-synthesis.v1 29f27bdd..., v2 90d0a215..., query-planner.v1 60324d87...) and match when re-read. I did not hash the schemas after the change.
- The audit golden tests stay green, and a new test shows the stored audit JSON equals the audit text.

Write-result shape (`AuditWriteResult` keeps its shape):
- `AuditWriter.write(in, rec): AuditWriteResult` is unchanged.
- New `AuditWriter.writeAll(in, rec): AuditOutcome(audit: AuditWriteResult, items: ItemsWriteResult)`.
- New `ItemsWriteResult` is `NoItems | Stored(written, unchanged, keptFirst) | Failed(kind)`.
- `RuntimeResult` gains `itemsWrite: Option[ItemsWriteResult] = None`, a defaulted field, so existing callers compile. The runtime calls `writeAll`.
- Items are written after the audit record. The item write is caught separately, and an audit failure does not stop the item attempt.
- `KeptFirst` and `Unchanged` count as `Stored`. An empty bundle gives `NoItems` and makes no call.

Tests added (all in AuditItemsSpec):
1. Every evidence ID in the audit's `evidence` array is returned by `evidenceItem`, with the audit's `contentHash`.
2. A repeat of the same question gives all `Unchanged`.
3. An item stored first with other provenance gives `KeptFirst`, and the first item stays.
4. An abstention with an empty bundle gives `NoItems`.
5. A throwing `writeItems` gives `Failed("IllegalStateException")`, the audit is still `Written`, and the answer is still VERIFIED.
6. The stored audit JSON is byte-identical to the audit text.
7. The file-backed `TableEvidenceBundles` over `FileItemTable` accepts the item keys, reads them after reopening, and a second write gives `Unchanged`.
8. `ForwardingReader.node` forwards to the inner reader.

Forwarding wrappers:
- `ForwardingReader` in RuntimeTestSupport now forwards `node` and `neighborsPage`.
- The anonymous `EvidenceBundles` in RuntimeSpec is a failing stand-in with no inner store. It now overrides `writeItems` (throws), `evidenceItemRecord` and `evidenceItem` (None), instead of using storage's default bodies. The same pattern is used in AuditItemsSpec's flaky store.
- `tests/adversarial/Q15Support.scala` (test-engineer's) has a `Forwarding` class that still lacks the new methods. It compiles, but it throws `UnsupportedOperationException` if used. I did not edit it. It needs to forward `node`, `neighborsPage`, `writeItems`, `evidenceItemRecord` and `evidenceItem`.

ASSUMPTIONS:
- A "failing item write" is a thrown exception from `writeItems`, such as a malformed or too-large item or a store error. Storage also validates before writing, so a bad item writes nothing.
- The new `ItemsWriteResult` is exposed beside `auditWrite` and not folded into it, which is the backward-compatible shape.

RISKS:
- Item writes are not atomic across items (storage R3). A crash leaves a prefix written, and a rerun is safe because identical items are `Unchanged`.
- If the audit write fails, items are still attempted, so an item can exist without an audit record. This is harmless because items are addressed by content ID.
- Q15Support is stale as described above.

MANUAL ACTION REQUIRED: None. No AWS call was made.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The wave-1 gate is satisfied from rag's side (`sbt check` green). service-engineer can read `GET /v1/evidence/{id}` through `EvidenceBundles.evidenceItem`. test-engineer should update Q15Support.

Prompt and schema versions: unchanged. Prompts are answer-synthesis v1 and v2 and query-planner v1. Schemas are answer v1 and v2, evidence-bundle v1, query-plan v1 and semantic-context v1. The audit record stays at `rag-audit@1`.

Allowed plan operations: unchanged from Phase 9. This wave added no plan operation and no query template.

Benchmark results: no separate benchmark run. The model-layer replay and `BenchmarkSpec` ran as part of `sbt check` and passed with the recording and benchmark files unchanged. I did not extract the Phase 9 figures from the log.
