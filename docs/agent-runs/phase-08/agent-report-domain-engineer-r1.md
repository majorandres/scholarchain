STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 08, wave 1 repair r1. Add embedding.voyageEndpoint, embedding.requestTimeoutSeconds and embedding.maxConsecutiveFailures to the core configuration contract, with env overrides, validation and tests.

FILES CREATED: none
FILES MODIFIED (all under modules/core/**):
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/EmbeddingConfigSpec.scala
(ConfigSpec.scala and the other core files that git shows as modified were already modified before this work order. I did not touch them.)

COMMANDS RUN:
- grep for `EmbeddingConfig(` outside modules/core. No matches in modules/ or tests/.
- `sbt core/Test/compile`, with the new tests added first. Output is in modules/core/target/p8-r1-red.log. It failed: 57 error lines, the first being `value voyageEndpoint is not a member of EmbeddingConfig` at EmbeddingConfigSpec.scala:136. This is the single red run.
- `sbt core/scalafmt core/Test/scalafmt` (own files only).
- `sbt check`, output in /home/majorandres/scholarchain/modules/core/target/p8-r1-check.log. XDG_RUNTIME_DIR=/tmp/claude-1001/x was set, and one sbt process ran at a time.

TEST RESULTS:
- `sbt check` is green. The log ends with "[success] Total time: 775 s (0:12:55.0), completed Nov 21, 2026, 1:23:45 AM" and "[info] Test marker updated after 9 passing test tasks". I observed the log's final lines after the process finished.
- EmbeddingConfigSpec: 12 tests, 0 failed. It was 8 before and gained 4 here. ConfigSpec: 49 tests, 0 failed.
- EmbeddingConfigSpec and ConfigSpec each ran 4 times in the log (Scala 3 and 2.12 passes plus the repeated check passes), with no failures in any.
- All other modules' test tasks in the log passed. Examples: hadoop, spark, storage (266 passed, 1 ignored) and integrationTests.

VALIDATION RESULTS:
- The new tests failed before the change (compile error in the red log). They pass after it.
- The change uses only the shared Scala 3 / 2.12 subset: a case class field addition and a validation list entry.
- Nothing outside modules/core/** was edited. No Git writes were made. VOYAGE_API_KEY and ANTHROPIC_API_KEY were not read or printed, and no .env files were read. No AWS, Voyage or Anthropic calls were made.

ASSUMPTIONS:
- The three new fields were appended after `voyageSecretId` on `EmbeddingConfig`, so positional constructors elsewhere would break. The grep found none outside core. storage's fakes and tests build the config through ConfigLoader.
- An empty-string endpoint is rejected by the `https://` prefix check, so the "non-empty" requirement is covered by it. The error message names both conditions.
- The three keys are not secrets. The defaults are committed in scholarchain-defaults.conf.

RISKS:
- Any consumer that builds `EmbeddingConfig` positionally would break. None exists today in modules/ or tests/. The full `sbt check` compiled and passed every module.
- requestTimeoutSeconds = 60 is PROVISIONAL and is marked as such in the comment. The human should confirm it.

MANUAL ACTION REQUIRED: Confirm the provisional 60-second timeout. Nothing else.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

One guard block occurred while I was waiting for sbt. The command `timeout 500 bash -c 'until grep ...; do sleep 10; done'` was blocked by guard class X1 (shell -c string). I did not work around it. I polled the log with plain `tail` and `grep` calls instead. This did not affect the work.

NEXT GATE: rag-engineer can write the Voyage client (V8) against `config.embedding.voyageEndpoint` and `config.embedding.requestTimeoutSeconds`. storage-engineer can replace the queue's hardcoded 3 with `config.embedding.maxConsecutiveFailures`. code-reviewer and test-engineer gates follow per the phase plan.

## Contract changes
`EmbeddingConfig` (a configuration contract, not a wire format) gained 3 fields. It has no schema-version field, and the config contract is `configVersion = 1`. I did not bump it, because adding keys with defaults is backward compatible for file and env consumers.
- Consuming modules: rag (Voyage client, will read voyageEndpoint and requestTimeoutSeconds) and storage (embedding queue, will read maxConsecutiveFailures). The services module reads the config through ConfigLoader.
- The case class constructor signature changed. No module constructs it directly.

## Stable ID formulas
Unchanged. No ID formula or wire format was touched.

## Configuration keys (names only)
Fields on `EmbeddingConfig` (appended after `voyageSecretId`):
- `voyageEndpoint: String`. Key `scholarchain.embedding.voyageEndpoint`, env `SCHOLARCHAIN_EMBEDDING_VOYAGE_ENDPOINT`. Default "https://api.voyageai.com/v1/embeddings". Validation: non-empty and starts with `https://`. A violation reports "embedding.voyageEndpoint must be non-empty and start with https://, was ...".
- `requestTimeoutSeconds: Int`. Key `scholarchain.embedding.requestTimeoutSeconds`, env `SCHOLARCHAIN_EMBEDDING_REQUEST_TIMEOUT_SECONDS`. Default 60, PROVISIONAL in the comment. Validation: positive (> 0).
- `maxConsecutiveFailures: Int`. Key `scholarchain.embedding.maxConsecutiveFailures`, env `SCHOLARCHAIN_EMBEDDING_MAX_CONSECUTIVE_FAILURES`. Default 3. Validation: positive (> 0). The embedding queue stops after this many consecutive failed batches.

Configuration precedence is unchanged: environment variable (`${?...}` in scholarchain.conf) over scholarchain-defaults.conf.

New tests in EmbeddingConfigSpec (4):
1. Defaults load for the three keys: the endpoint URL, 60 and 3.
2. The three env overrides take effect.
3. voyageEndpoint rejects "", "http://api.voyageai.com/v1" and "api.voyageai.com".
4. requestTimeoutSeconds and maxConsecutiveFailures reject 0 and negative values.
