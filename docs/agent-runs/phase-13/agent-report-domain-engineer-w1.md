STATUS: BLOCKED-ON (core work complete and green; `sbt check` cannot pass because the new G5 rule breaks five tests in other owners' modules)
OWNER: domain-engineer
WORK ORDER: Phase 13 wave 1: retrieval mode, M5 audit fields, G5 TTL rule, all in modules/core

FILES CREATED:
- modules/core/src/test/scala/org/scholarchain/core/Phase13Spec.scala

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/ServiceRecords.scala
- modules/core/src/main/scala/org/scholarchain/core/AuditRecords.scala
- modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- modules/core/src/test/scala/org/scholarchain/core/Phase9Spec.scala (the H3 test now also sets the idempotency TTL to 60, so it passes under G5)

OUTPUTS (logs)
- /tmp/claude-1001/p13-domain-red.log (red 1: Phase13Spec written first, `core/Test/compile` fails with 32 errors, "Not found: RetrievalMode" and the new audit fields)
- /tmp/claude-1001/p13-domain-g5-red.log (red 2: G5 rule temporarily disabled, then `testOnly Phase13Spec` reports "Failed: Total 9, Failed 1 ... G5: ... longer than ... is refused ... expected a violation". I restored the rule afterwards.)
- /tmp/claude-1001/p13-domain-coretest.log (green: `core/test` reports "Passed: Total 362, Failed 0, Errors 0, Passed 362")
- /tmp/claude-1001/p13-domain-check.log (full `sbt check`, failed, see below)
- /tmp/claude-1001/p13-domain-fmt.log (scalafmt on core)

COMMANDS RUN (all with XDG_RUNTIME_DIR=/tmp/claude-1001/x): `sbt core/Test/compile` (red), `sbt "core/testOnly org.scholarchain.core.Phase13Spec"` (red for G5, then green), `sbt core/scalafmt core/Test/scalafmt` (reformatted 1 source), `sbt check` (failed), `sbt core/test` (green).

TEST RESULTS:
- Phase13Spec has 9 tests and all pass with the real rule. They cover RetrievalMode parse and fromJson, an old record round trip, the new fields round trip, omission of `fused`, a bad stored value, and G5 refused (longer TTL) and accepted (equal, shorter and default).
- `core/test`: 362 passed, 0 failed.
- `sbt check`, run before the Phase9Spec fix:
  - It did not finish. My `timeout 590` killed it (rc=124) while the Spark tests were running.
  - Before that it reported: core 1 failure (Phase9Spec H3, fixed since); storage 1 of 362; rag 2 of 435; services 1 of 107. Some of the other totals printed (390, 212, 57) were not attributed to a module.
  - The final "sbt check passed" line was never reached, so it was not observed.
  - Re-running after the fix would still fail on the four tests below.

VALIDATION RESULTS: The old Phase 9 audit records (3 of the 4 checked: answered-old, abstain-old, answered-new) read back with the new fields None and write the same bytes. The existing P2 byte-for-byte test over all 4 still passes. No schema version changed.

ASSUMPTIONS:
- core has no top-level request model. It only has `QueryConstraints`, the body's `constraints` object, and services parses the body itself in `QueryService.parse`. So `retrievalMode` is a standalone type with a parse function. It is not a `QueryConstraints` field. Adding one would change that record's `Keys` and wire shape, and the constraint-only record would not fit the top-level body field.
- `RetrievalMode.Violation` is the fixed error text. Callers should wrap it in 400 INVALID_REQUEST.
- The new audit fields have defaults (`= None`), so rag's existing `RagAuditRecord(...)` call in `Audit.scala` still compiles.

RISKS:
- G5 breaks existing tests that set only one TTL (see below). A deployment that sets the idempotency TTL above the session TTL now fails to load its configuration. The defaults are both 86400, so they are fine.
- Tests that set a longer idempotency TTL on purpose cannot keep doing so under the new rule. The services test M1d "a claim that outlives its job" does this and needs a design decision.

MANUAL ACTION REQUIRED: None for the human. The orchestrator must route the four failing tests below.

BLOCKED-ON OWNER: storage-engineer, rag-engineer and service-engineer (one failing test or more each). Their tests live in their own `modules/*/src/test/**` trees.
BLOCKED-ON EVIDENCE (config error: `services.idempotency.ttlSeconds must be <= rag.runtime.sessionTtlSeconds`):
- modules/storage/src/test/scala/org/scholarchain/storage/Phase10JobsSpec.scala:222 ("TTL sources...") sets idempotency 5678 and session 1234.
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeOptionsSpec.scala ("H3: RuntimeOptions is read from the configuration...") sets session 456 and leaves idempotency at 86400.
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeBudgetSpec.scala ("H3: the session expires after...") sets session 777 and leaves idempotency at 86400.
- modules/services/src/test/scala/org/scholarchain/services/RepairRound1Spec.scala ("M1d: a claim that outlives its job...") sets idempotency 400000 and session 86400. The test builds exactly the situation G5 now refuses, so its owner must reshape it, for example by building the config without the loader.

Fix for the first three: set both TTLs, with the idempotency TTL at most the session TTL. Each owner fixes their test in their own wave run.

NEXT GATE: after the three owners adjust those tests, rerun `sbt check` from the root. Run it without the 590 s timeout I used; the full check takes more than 10 minutes here. The core part is already green.

## Contract changes
- New `RetrievalMode` (ServiceRecords.scala). Consumers: rag, services.
- `rag-audit@1` gains optional `requestId`, `traceId` and `retrievalMode`. The schema version stays `rag-audit@1`, because the fields are optional and additive, and the scaladoc says so. Consumers: rag (writer), services (reader and explain API), storage (stores the text).
- New configuration rule G5. Consumers: every module that loads configuration (the tests above).
- No stable ID, wire example or existing frozen file changed.

## API for downstream
- Type: `org.scholarchain.core.RetrievalMode`, a sealed trait extending `WireValue`.
- Members: `RetrievalMode.Fused` ("fused"), `RetrievalMode.Graph` ("graph"), `RetrievalMode.Vector` ("vector").
- `RetrievalMode.Default` is `Fused`. `RetrievalMode.values` lists all three.
- `RetrievalMode.parse(s: String): Either[String, RetrievalMode]` is exact and case-sensitive. Any other value gives `Left(RetrievalMode.Violation)`, the text `retrievalMode must be one of: fused, graph, vector`. The caller's text is never echoed.
- `RetrievalMode.fromJson(v: Option[ujson.Value]): Either[String, RetrievalMode]` reads the body field. An absent field or JSON null gives `Fused`. A string goes to `parse`. A non-string gives the same `Violation`.
- For services: the request body key is `retrievalMode`, a top-level sibling of `question`, `mode` and `constraints`. Add it to the `TopLevel` allowlist, map `Left` to 400 INVALID_REQUEST, and put the mode in the idempotency body hash. The existing `Hashing.canonicalJsonHash(json)` already covers a field present in the raw body.
- For rag: `RagAuditRecord` has three new trailing fields with defaults. They are `requestId: Option[String]`, `traceId: Option[String]` and `retrievalMode: Option[RetrievalMode]`.
- JSON keys: `requestId`, `traceId`, `retrievalMode`, in that order, after `scoreComponents`.
- Writer behaviour: `requestId` and `traceId` are omitted when None. `retrievalMode` is omitted when None or `Some(Fused)`. A stored `"fused"` reads as `Some(Fused)` and writes back without the key.
- Reader behaviour: an unknown mode or a non-string ID gives a path-named Left.
- `validate`: a present `requestId` or `traceId` must not be empty.
- Configuration: `services.idempotency.ttlSeconds` must be <= `rag.runtime.sessionTtlSeconds`. The error text is `services.idempotency.ttlSeconds must be <= rag.runtime.sessionTtlSeconds, got X and Y`.

## Stable ID formulas
Unchanged.

## Configuration keys (names only)
- `services.idempotency.ttlSeconds`
- `rag.runtime.sessionTtlSeconds`
- No new key was added. The environment variables are `SCHOLARCHAIN_SERVICES_IDEMPOTENCY_TTL_SECONDS` and `SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS`.
