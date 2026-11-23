# domain-engineer, wave 2 (repair round 1) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 11 wave 2 (repair round 1), `docs/agent-runs/phase-11/prompt.md`, findings D1 and D2 from the test-engineer w1 report, plus the new key `services.http.requestReadTimeoutMs`.

FILES CREATED:
- modules/core/src/test/scala/org/scholarchain/core/Round1ConfigSpec.scala

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- modules/core/src/main/resources/scholarchain.conf
- modules/core/src/main/resources/scholarchain-defaults.conf
- modules/core/src/test/scala/org/scholarchain/core/Phase10Spec.scala

OUTPUTS (logs, not deliverables), all under modules/core/target/:
- p11-r1-domain-red1.log: compile failure, because the tests used the missing field.
- p11-r1-domain-red.log: 3 tests fail on D1 and D2.
- p11-r1-domain-green.log
- p11-r1-domain-fmt.log
- p11-r1-domain-check.log

Diff summary:
- Configuration.scala:
  - D1: the `llm.anthropicSecretId` and `embedding.voyageSecretId` checks now use `forall(_.trim.isEmpty)`. A blank or whitespace value is refused, and the message names the key.
  - D2: removed `, was <raw>` from every message that echoed a raw string. The affected keys are:
    - the `provider` enum helper, which covers `llm.provider`, `embedding.provider` and `services.auth.mode`;
    - `strictBoolean`;
    - `storage.neptune.loaderParallelism`;
    - `llm.adjudicationEffort`, `llm.plannerEffort` and `llm.synthesisEffort`;
    - `embedding.dtype`;
    - `embedding.voyageEndpoint`;
    - `rag.ranking.bridgeMetric`;
    - `spark.windowInclusionRule`.
  - D2: `spark.comparison.baseline` and `spark.comparison.target` used to print the window name. They now read `spark.comparison.<baseline|target> names a window that is not in spark.windows`. The enum messages keep the key and the allowed values.
  - Key: `ServicesHttpConfig` gained a fourth field, `requestReadTimeoutMs: Int`.
  - Key: a new companion object holds `MinRequestReadTimeoutMs = 1000` and `MaxRequestReadTimeoutMs = 60000`.
  - Key: it is parsed from `services.http.requestReadTimeoutMs`, and `validateServices` checks it is within [1000, 60000].
- scholarchain.conf: `requestReadTimeoutMs = ${?SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS}` under `services.http`.
- scholarchain-defaults.conf: `requestReadTimeoutMs = 5000` under `services.http`.
- Phase10Spec.scala: the defaults assertion is now `ServicesHttpConfig(8080, "0.0.0.0", 16384, 5000)`.
- Round1ConfigSpec.scala (10 tests):
  - D1: blank anthropic secret ID, blank voyage secret ID, and a control that a valid ID loads.
  - D2: the number of variables read from the conf file, a sweep, and the key-plus-allowed-values message.
  - D2 sweep: the sweep reads every `${?SCHOLARCHAIN_*}` name out of `scholarchain.conf` itself and sets each to a sentinel, plain and padded. A new variable is therefore covered automatically.
  - Key: the default of 5000, the env override, the bounds 1000 and 60000 accepted, and 999, 0, -5, 60001, "abc", "1.5" and "" refused with the key named.

TEST RESULTS:
- Red:
  - `p11-r1-domain-red1.log` is a compile failure on `requestReadTimeoutMs`.
  - `p11-r1-domain-red.log` is `core/testOnly Round1ConfigSpec`, Failed 3 of 10:
    - "D1 a blank anthropic secret id is refused, naming the key"
    - "D1 a blank voyage secret id is refused, naming the key"
    - "D2 no refusal message echoes a raw string from any environment variable"
  - The D2 diff listed the leaking variables, which include `SCHOLARCHAIN_SERVICES_AUTH_MODE`, `LLM_PROVIDER`, `EMBEDDING_DTYPE`, the three effort variables, `NEPTUNE_LOADER_PARALLELISM`, `RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN` and `SPARK_COMPARISON_BASELINE`.
- Green (`p11-r1-domain-green.log`):
  - `core/test`: Passed 353, Failed 0.
  - `integrationTests/testOnly ConfigOmissionSpec`: Passed 9, Failed 0.
  - So CFG-1 and CFG-3 are green.

VALIDATION RESULTS:
Full `sbt check` was run alone, with no other sbt process running. The log is `p11-r1-domain-check.log`.

Per-task counts, in log order. I did not map each line to its project:
- Passed 353 (core, the same count as the green run)
- Passed 372, Ignored 1
- Passed 57
- Passed 212
- Passed 430
- Passed 96
- Passed 492
- Passed 201
- `integrationTests`: Failed 6, Passed 369, Total 375. The task ended with `[error] (integrationTests / Test / test) sbt.TestsFailedException`, total time 897 s.

The scalafmt check passed. The 6 failures are exactly the expected ones, and nothing else failed:
- StaleVectorSpec (rag-engineer, D3):
  - STALE-1 hits of another embedding model are excluded or labelled stale
  - STALE-1 hits of an old template version are excluded or labelled stale
  - STALE-3 the current hits next to a stale one are kept
- SlowClientSpec (service-engineer, D4):
  - SLOW-1 stalled request bodies do not take the service away from other callers
  - SLOW-2 a stalled body does not stay open forever: the server answers or closes it
  - SLOW-3 many connections with an unfinished header do not block a normal call

ConfigOmissionSpec passed 9 of 9 inside the full check.

Decision on numeric values in D2: parsed numeric values stay in messages, for example `..., was 999`. A value that parses as an Int, Long or Double cannot be a pasted token or secret, so it carries no leak risk. Every message that would print a raw String no longer does. The sweep also showed that Typesafe's own `ConfigException` messages for non-numeric input do not echo the value. The `"abc"`, `"1.5"` and `""` cases passed, and each message named the key.

ASSUMPTIONS:
- `ServicesHttpConfig` is built only inside core. A grep found no other constructor call, so adding a field with no default breaks no other module. Consumers that read `.services.http` just gain a field.
- Upper bound 60000 ms: above a minute, a stalled client holds a server worker longer than a typical load-balancer idle timeout (about 60 s), so a longer wait buys nothing. Lower bound 1000 ms: below one second, an honest slow client or network jitter is cut off.
- Existing JSON and the Phase 9/10 wire formats are untouched. This is an additive configuration field only, and `configHash` changes only because a key was added.

RISKS:
- SubagentStop hook: the hook fires only when I end my run, so I have not observed its refusal text and cannot quote it. The failing tests are all in `tests/**` and are not mine, so the hook may refuse completion.
- Refusal-message wording changed for the enum, boolean, endpoint and comparison messages (the `, was X` suffix is gone). I grepped the other modules and `tests/**` and found nothing asserting the removed text. Other modules' own messages, such as `modules/spark` `Pipeline.scala` `--flag ... was v` and the storage `require` messages, are outside core. They are not environment-variable echoes, and I did not check them further.
- `sbt core/scalafmt` reformatted one test file, which is the new `Round1ConfigSpec.scala`. The file changed on disk after I wrote it. That is the formatter's output, and the later green and check runs used it.

MANUAL ACTION REQUIRED: None.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: service-engineer wires `services.http.requestReadTimeoutMs` into the server (D4). rag-engineer fixes D3. Then `sbt check` should be fully green, and code-reviewer reviews.

Contract changes:
- `ServicesHttpConfig` (configuration record, not a wire format; not serialized to JSON) gains `requestReadTimeoutMs: Int` as its fourth field. Consumers: `services` (HttpLayer, which builds the server from `services.http`) and the test code in `tests/**` and `modules/services/src/test/**` that reads `services.http`.
- New env variable `SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS`.
- Refusal message wording changed (see Risks).
- No schema version change.

Stable ID formulas: none changed.

Configuration keys (names only):
- Added: `services.http.requestReadTimeoutMs`, with env variable `SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS`. Default 5000; bounds 1000 to 60000.
- Behavior changed, with no new key: `llm.anthropicSecretId` and `embedding.voyageSecretId` now refuse blank values.
