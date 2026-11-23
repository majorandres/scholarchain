# Phase 11 — repair round 1 (wave 2)

Source of the findings: test-engineer's wave-1 tests (`agent-report-test-engineer-w1.md`, D1 to D4, red log `logs/w1-check.log`) and the coverage map's WEAK finding W2 (`coverage-map.md` row 7c), routed to spark-engineer, which exposed D5 to D7. The owners worked in series, one sbt at a time.

## Findings, owners and files

| ID | Severity | Finding | Owner | Files changed | Test shown failing first, then passing |
|---|---|---|---|---|---|
| D1 | major | A blank or whitespace-only `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` or `SCHOLARCHAIN_VOYAGE_SECRET_ID` was accepted for the selected provider | domain-engineer | `modules/core/src/main/scala/org/scholarchain/core/Configuration.scala` | `tests/adversarial/ConfigOmissionSpec.scala` CFG-1; `modules/core/src/test/scala/org/scholarchain/core/Round1ConfigSpec.scala` "D1 a blank anthropic secret id …", "D1 a blank voyage secret id …" (red: `modules/core/target/p11-r1-domain-red.log`) |
| D2 | minor | Refusal messages echoed raw string values from the environment | domain-engineer | `Configuration.scala` | `ConfigOmissionSpec` CFG-3; `Round1ConfigSpec` "D2 no refusal message echoes a raw string …" (same red log) |
| (key) | — | New key `services.http.requestReadTimeoutMs` (default 5000, bounds 1000 to 60000), for D4 | domain-engineer | `Configuration.scala`, `modules/core/src/main/resources/scholarchain.conf`, `modules/core/src/main/resources/scholarchain-defaults.conf`, `modules/core/src/test/scala/org/scholarchain/core/Phase10Spec.scala` | `Round1ConfigSpec` key tests (red: compile failure, `p11-r1-domain-red1.log`) |
| D3 | major | Semantic hits of another embedding model or an old template version were shown as normal context | rag-engineer | `modules/rag/src/main/scala/org/scholarchain/rag/SemanticStage.scala`, `modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala`, `modules/rag/README.md` | `tests/adversarial/StaleVectorSpec.scala` STALE-1 (two) and STALE-3; `modules/rag/src/test/scala/org/scholarchain/rag/StaleVectorsSpec.scala` (red: `modules/rag/target/p11-r1-rag-red.log`; the red state used a stub returning 0 for the new count, as the report states) |
| D4 | major | Stalled request bodies or headers took the HTTP service away from every caller | service-engineer | `modules/services/src/main/scala/org/scholarchain/services/HttpLayer.scala`, `modules/services/README.md` | `tests/integration/SlowClientSpec.scala` SLOW-1 to SLOW-3; `modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala` RT-1 to RT-3 (red: `modules/services/target/p11-r1-services-red.log`) |
| D5 | major | A Spark run over no works crashed on a null `sum` (`CanonicalBuilder.scala:83`, `TemporalComparison.scala:261`) | spark-engineer | `modules/spark/src/main/scala/org/scholarchain/spark/CanonicalBuilder.scala`, `TemporalComparison.scala` | `modules/spark/src/test/scala/org/scholarchain/spark/P11EmptyInputSpec.scala` "W2 empty: …" (red: `modules/spark/target/p11-r1-spark-red.log`) |
| D6 | major | A zero-row partitioned Parquet table had no schema, so the export failed | spark-engineer | `modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala` | `P11EmptyInputSpec` "W2 isolated: the write and the export complete …" |
| D7 | minor | Job 2 and job 3 counters were missing for windows with no rows | spark-engineer | `modules/spark/src/main/scala/org/scholarchain/spark/CoauthorGraphBuilder.scala`, `CollaborationMetrics.scala` | `P11EmptyInputSpec` "W2 isolated: summaries, invariants and rejects stay valid" |

Severities D5 to D7 are the orchestrator's, by T7 (D5 and D6 break a run outright; D7 is a reporting gap).

`SparkVersions.Metric` is unchanged: no value on non-empty input changed. The recording hashes are unchanged (checked by the orchestrator after D3); the replay figures match the Phase 9 and 10 baseline, claims VERIFIED 90.1 % (219/243).

## `sbt check` logs of the round
| Step | Log | Result |
|---|---|---|
| domain-engineer | `modules/core/target/p11-r1-domain-check.log` | red only on StaleVectorSpec (3) and SlowClientSpec (3), as routed |
| service-engineer | `modules/services/target/p11-r1-services-check.log` | red only on StaleVectorSpec (3), as routed |
| rag-engineer | `modules/rag/target/p11-r1-rag-check.log` | `[success]` 913 s, marker updated |
| spark-engineer | `modules/spark/target/p11-r1-spark-check.log` | `[success]` 925 s, marker updated |
| test-engineer rerun | `tests/target/p11-r1-te-check.log`, copied to `logs/r1-te-check.log` | `[success]` 1016 s, "Test marker updated after 9 passing test tasks" |

The test-engineer rerun: integrationTests 375 passed (278 adversarial, 90 integration, 7 contracts), every task 0 failed, 1 ignored (the AWS-tagged `AwsStoresContractSuite`). All 8 wave-1 red tests are green. 105 new tests in the phase, all green.

## Cross-module check
spark-engineer now writes an empty table unpartitioned. test-engineer read the storage readers: storage reads no Parquet and never lists a directory; `LoadManifest` accepts only CSV or JSONL under `export/` with `rows >= 0`. No reader depends on the layout, so no test was added.

## Process notes
- service-engineer's first red attempt hung until its shell timeout; its first `sbt check` was killed by its own `timeout 590` and the log overwritten. The valid run is the second.
- Leftover polling loops from wave 0 to 2 agents were stopped by the orchestrator (see `orchestrator-notes.md`). rag-engineer killed one of its own.
- test-engineer kept an ANSI-stripped copy of its log at `/tmp/p11clean.log`, outside the repository (not an owned path, not evidence). The orchestrator's copy is `logs/r1-te-check.log`.
