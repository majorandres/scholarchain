# Phase 08 — Human gate (2026-11-21)

**Decision: ACCEPTED after repair-01.** Phase 8 (embeddings and semantic context) passes the gate. The decisions are V-H1 to V-H19 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What is accepted
- **Code:**
  - `modules/rag/**`: the document templates, chunking, the Voyage client, `semantic-context@1`, `EmbedMain` (`record-fixture`, `run`, `query`) and the recorded fixture;
  - `modules/storage/**`: the embedding port and queue, text chunks, the vector store, the file and in-memory fakes, and repair 01;
  - the embedding, Voyage and semantic-context keys in `modules/core`;
  - `prompts/schemas/semantic-context.v1.schema.json`.
- **Side wave E and follow-up 02,** ratified in V-H4 and V-H7:
  - the guard deny table and the launcher denies;
  - `settings.json` and `.mcp.json`;
  - the schema-version sections;
  - the README edits.
- **Final gate:**
  - `sbt check` exit 0 in 812 s, 0 failures, and the test marker updated (`logs/phase-08-validation-r1.log`);
  - totals 204, 212, 270 (1 ignored: the AWS integration suite), 112, 57, 337, 191 and 201;
  - rag has 0 skipped tests, and all 10 replay queries have their expected unit in the top 3;
  - every repair fix has a test shown failing before it (`logs/red-r1-*.log`).
- **Evidence.** Only the human made Voyage calls, and no AWS call was made.
  - `record-fixture`: 2 calls, 5,872 tokens; the hashes match `fixture-frozen-w1/`.
  - Run 1 on r4: 9,550 units embedded, 77 calls, 2,964,658 tokens, 0 rejected, 159.1 units/s (`logs/w3-run1.log`).
  - Run 2: all 9,550 units skipped, `voyageCalls=0` (`logs/w3-run2.log`).
  - Cost: 2,970,530 tokens, inside Voyage's free tokens.

## Dispositions
**Wave-4 review (`review-report.md`):**
- **Fixed in repair-01:** findings 1 to 6. For finding 4, the token cap and the cost are fixed; its ledger part is carried (V-H17).

**Repair-01 re-review (`review-report-2.md`, APPROVE):**
- **Carried to Phase 13, before the first real embedding run:** minor findings 1 to 4 (V-H17).
- **Recorded:** nits 5 and 6.

## Open before Phase 14 (human)
- **Embedding:** embed only the served run, once per set of indexes (V-H1). The runbook states this.
- **Phase 13 carries:**
  - the embedding job's S3 scope (S2) and the container settings (V-H5);
  - the guard follow-ups (V-H10);
  - the AWS API MCP server (V-H15);
  - the re-review minors (V-H17).
- **Keep until the Phase 9 gate:** `modules/storage/target/w3-fake-r1`, `modules/rag/target/w3-store` and `modules/spark/target/w3-r4`.

**Accepted commit (as recorded in commit.txt):** 850fbb0b017ba9dd77b46aa03843e8d1ffbfaf97
